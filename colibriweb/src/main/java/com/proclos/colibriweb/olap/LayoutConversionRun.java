package com.proclos.colibriweb.olap;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.XMLUtil;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * The conversion run of stored layouts to version 2 ({@link LayoutConversion}; plan view-layout-storage.md §5.2): every
 * View and dashboard view, or a project's, in the background, one transaction per layout. Needs the OLAP databases:
 * a layout whose dimensions can't be loaded stays as it is and is listed. Run after a release and after importing
 * another installation's projects (the cutover's merge): it changes nothing a second time. The dimensions are loaded
 * without access restrictions (no user, no portal group), so the children are the dimension's own.
 */
@ApplicationScoped
public class LayoutConversionRun {

    private static final Logger log = LogManager.getLogger(LayoutConversionRun.class);

    /** Transaction timeout per layout: loading a large dimension with its dynamic elements may take minutes. */
    private static final int TIMEOUT_SECONDS = 900;
    private static final int MAX_LISTED = 200;

    @Inject
    EntityManager em;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "layout-conversion");
        t.setDaemon(true);
        return t;
    });

    private final AtomicBoolean running = new AtomicBoolean();
    private volatile State state;

    /** The state of the last (or running) run. */
    public static final class State {
        public boolean running;
        public boolean dryRun;
        public Long projectId;
        public String requestedBy;
        public Instant started;
        public Instant finished;
        public int total;
        public int done;
        public int converted;
        public int unchanged;
        public int kept;
        public int failed;
        public int dimensionsOpened;
        public int namesFixed;
        public long charactersBefore;
        public long charactersAfter;
        /** Layouts kept or failed, with the reason (at most 200). */
        public List<String> notConverted = Collections.synchronizedList(new ArrayList<>());
        /** Selected elements that no longer resolve, in how many layouts; listed per layout (at most 200 layouts). */
        public int unresolvedSelections;
        /** Entries never shown, removed (LayoutConversion.dropNeverShown); listed in the log per layout. */
        public int neverShownRemoved;
        public int layoutsWithUnresolved;
        public List<String> unresolved = Collections.synchronizedList(new ArrayList<>());
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    public State state() {
        return state;
    }

    /** Starts a run; false if one is running. */
    public boolean start(Long projectId, boolean dryRun, String requestedBy) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        State s = new State();
        s.running = true;
        s.dryRun = dryRun;
        s.projectId = projectId;
        s.requestedBy = requestedBy;
        s.started = Instant.now();
        state = s;
        worker.submit(() -> {
            try {
                run(s);
            } catch (Exception e) {
                log.error("Layout conversion failed: " + e.getMessage(), e);
                s.notConverted.add("run: " + e.getMessage());
            } finally {
                s.running = false;
                s.finished = Instant.now();
                running.set(false);
            }
        });
        return true;
    }

    private void run(State s) {
        @SuppressWarnings("unchecked")
        List<Number> ids = QuarkusTransaction.requiringNew().call(() -> {
            var q = em.createNativeQuery("select id from component where dtype in (101, 111) and xml_native is not null"
                    + (s.projectId != null ? " and project_id = :p" : "") + " order by id");
            if (s.projectId != null) {
                q.setParameter("p", s.projectId);
            }
            return q.getResultList();
        });
        s.total = ids.size();
        log.info("Layout conversion" + (s.dryRun ? " (dry run)" : "") + ": " + ids.size() + " layouts");
        Map<Long, DynamicElementCache> caches = new HashMap<>(); // per connection, for the global dynamic elements
        for (Number n : ids) {
            long id = n.longValue();
            try {
                QuarkusTransaction.requiringNew().timeout(TIMEOUT_SECONDS).call(() -> {
                    convert(id, s, caches);
                    return null;
                });
            } catch (Exception e) {
                s.failed++;
                note(s, id + ": failed: " + e.getMessage());
                log.warn("Layout conversion: view " + id + " failed: " + e.getMessage(), e);
            }
            s.done++;
        }
        log.info("Layout conversion" + (s.dryRun ? " (dry run)" : "") + " finished: " + s.converted + " converted, " + s.unchanged + " unchanged, " + s.kept
                + " kept, " + s.failed + " failed; " + s.dimensionsOpened + " dimensions with open expansions, " + s.namesFixed + " names fixed; "
                + s.charactersBefore + " -> " + s.charactersAfter + " characters");
    }

    private static void note(State s, String line) {
        if (s.notConverted.size() < MAX_LISTED) {
            s.notConverted.add(line);
        }
    }

    private void convert(long id, State s, Map<Long, DynamicElementCache> caches) throws Exception {
        View view = em.find(View.class, id);
        String xml = (String) em.createNativeQuery("select cast(xml_native as text) from component where id = :id").setParameter("id", id).getSingleResult();
        if (view == null || xml == null) {
            return;
        }
        Connection connection = view.getConnection();
        if (connection == null || (view.getProject() != null && Boolean.FALSE.equals(view.getProject().getActive()))) {
            s.kept++;
            note(s, id + " " + view.getName() + ": no connection, or the project is deactivated");
            return;
        }
        Element root = XMLUtil.stringTojdom(xml);
        DynamicElementCache cache = caches.computeIfAbsent(connection.getId(), k -> new DynamicElementCache());
        java.util.Set<String> cubeDimensions = cubeDimensions(connection, view.getType());
        LayoutConversion.Outcome outcome = LayoutConversion.convert(root, new LayoutConversion.Dims() {
            @Override
            public LayoutConversion.Dim of(String name) throws Exception {
                return dim(connection, name, cache, id);
            }

            @Override
            public boolean inCube(String name) {
                return cubeDimensions == null || cubeDimensions.contains(name);
            }
        });
        if (outcome.keptBecause != null) {
            s.kept++;
            note(s, id + " " + view.getName() + ": " + outcome.keptBecause);
            return;
        }
        if (!outcome.unresolved.isEmpty()) {
            s.unresolvedSelections += outcome.unresolved.size();
            s.layoutsWithUnresolved++;
            if (s.unresolved.size() < MAX_LISTED) {
                s.unresolved.add(id + " " + view.getName() + ": " + outcome.unresolved.size() + " (" + String.join("; ", outcome.unresolved.subList(0,
                        Math.min(5, outcome.unresolved.size()))) + (outcome.unresolved.size() > 5 ? "; …" : "") + ")");
            }
        }
        if (!outcome.neverShown.isEmpty()) {
            s.neverShownRemoved += outcome.neverShown.size();
            log.info("Layout conversion" + (s.dryRun ? " (dry run)" : "") + ": view " + view.getName() + " (" + id + "): " + outcome.neverShown.size()
                    + " entries never shown removed: " + String.join("; ", outcome.neverShown));
        }
        s.dimensionsOpened += outcome.dimensionsOpened;
        s.namesFixed += outcome.namesFixed;
        if (!outcome.changed) {
            s.unchanged++;
            return;
        }
        String after = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true)).outputString(root);
        s.charactersBefore += xml.length();
        s.charactersAfter += after.length();
        s.converted++;
        log.info("Layout conversion" + (s.dryRun ? " (dry run)" : "") + ": view " + view.getName() + " (" + id + "): " + outcome + ", " + xml.length() + " -> "
                + after.length() + " characters");
        if (!s.dryRun) {
            // SQL, as M34/M41: the entity's modification date stays (a conversion is no edit)
            em.createNativeQuery("update component set xml_native = cast(:xml as xml) where id = :id").setParameter("xml", after).setParameter("id", id)
                    .executeUpdate();
        }
    }

    /**
     * Removes the selected elements of one layout that no longer resolve (§5.4; the caller's transaction). Null when a
     * dimension of the layout can't be loaded.
     */
    public List<String> removeUnresolved(View view) throws Exception {
        return removeUnresolved(view, false);
    }

    /** As {@link #removeUnresolved(View)}; {@code dryRun}: only what would be removed, nothing written. */
    public List<String> removeUnresolved(View view, boolean dryRun) throws Exception {
        String xml = storedXml(view.getId());
        if (xml == null || view.getConnection() == null) {
            return List.of();
        }
        Element root = XMLUtil.stringTojdom(xml);
        DynamicElementCache cache = new DynamicElementCache();
        java.util.Set<String> cubeDimensions = cubeDimensions(view.getConnection(), view.getType());
        List<String> removed = LayoutConversion.removeUnresolved(root, new LayoutConversion.Dims() {
            @Override
            public LayoutConversion.Dim of(String name) throws Exception {
                return dim(view.getConnection(), name, cache, view.getId());
            }

            @Override
            public boolean inCube(String name) {
                return cubeDimensions == null || cubeDimensions.contains(name);
            }
        });
        if (removed != null && !removed.isEmpty() && !dryRun) {
            String after = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true)).outputString(root);
            writeXml(view, after);
            log.info("View " + view.getName() + " (" + view.getId() + "): " + removed.size() + " dimensions not in the cube and selected elements that no longer resolve removed: "
                    + String.join("; ", removed));
        }
        return removed;
    }

    /** A View's stored layout as it is, null for none. */
    private String storedXml(long viewId) {
        return (String) em.createNativeQuery("select cast(xml_native as text) from component where id = :id").setParameter("id", viewId)
                .getSingleResult();
    }

    /** The version too: a client holding the one read before must not overwrite the written layout unnoticed. */
    private void writeXml(View view, String xml) {
        em.createNativeQuery("update component set xml_native = cast(:xml as xml), version = coalesce(version, 0) + 1 where id = :id")
                .setParameter("xml", xml).setParameter("id", view.getId()).executeUpdate();
        em.refresh(view);
    }

    /** The names of the cube's dimensions, null without a cube (a dashboard's filter view): then all count. */
    private static java.util.Set<String> cubeDimensions(Connection connection, String cube) throws Exception {
        if (cube == null || cube.isBlank()) {
            return null;
        }
        com.proclos.joc.IDatabase database = connection.getDatabase();
        com.proclos.joc.ICube c = database != null ? database.getCubeByName(cube) : null;
        if (c == null) {
            return null;
        }
        java.util.Set<String> names = new java.util.HashSet<>();
        for (com.proclos.joc.IDimension d : c.getDimensions()) {
            names.add(d.getName());
        }
        return names;
    }

    private LayoutConversion.Dim dim(Connection connection, String name, DynamicElementCache cache, long viewId) throws Exception {
        ManagedDimension md = connection.getDimensionByName(name, false); // not managedDimension(): no additions during a conversion
        if (md == null) {
            return null;
        }
        com.proclos.joc.IDatabase database = connection.getDatabase();
        if (database == null || database.getDimensionByName(name) == null) {
            return null; // the OLAP database isn't there (yet), or no longer has the dimension
        }
        DynamicDimension dw = md.getDynamicDimension(null, null, false, cache, viewId);
        if (dw == null || dw.getDimension() == null) {
            return null;
        }
        LayoutOpenings.Tree tree = dw.layoutTree();
        return new LayoutConversion.Dim() {
            @Override
            public LayoutOpenings.Tree tree() {
                return tree;
            }

            @Override
            public boolean resolves(String elementName) {
                return dw.resolvesLayoutName(elementName); // a ranking's classes too: elements of its tree
            }

            @Override
            public String treeNameOf(long dynId) {
                String byId = dw.getDynamicForrest().getTreeNameById(dynId); // without building every element
                if (byId != null) {
                    return byId;
                }
                for (ITreeManager t : dw.getDynamicForrest().getAll()) {
                    if (String.valueOf(dynId).equals(String.valueOf(t.getId()))) { // as initFromConfig compares them
                        return t.getName();
                    }
                }
                return null;
            }
        };
    }
}
