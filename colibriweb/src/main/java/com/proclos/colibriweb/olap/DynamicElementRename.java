package com.proclos.colibriweb.olap;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;

/**
 * A renamed dynamic element keeps its layouts: since layout version 2 the tree name (prefix + name) is the only
 * reference to it (resource/doc-internal/plans/view-layout-storage.md §5.2), so the layouts that name it are rewritten
 * in the same transaction. A global element's: every layout of its connection; a view-local one's: its view's. In
 * those, every path segment equal to the old tree name (compared in NFC: stored layouts hold the view-local prefix as
 * U+0387 or U+00B7) is renamed: entries, expansion names and open paths of the element's dimension, and the sections
 * of every dimension (they hold outer paths, which may run through the element).
 */
public final class DynamicElementRename {

    private static final Logger log = LogManager.getLogger(DynamicElementRename.class);

    private DynamicElementRename() {
    }

    /** After saving {@code de}: rewrites its layouts when its name changed since it was loaded. Returns the layouts changed. */
    public static int afterSave(EntityManager em, DynamicElement de) {
        if (de.getOrigName() == null || de.getName() == null || de.getOrigName().trim().equals(de.getName().trim()) || de.getDimension() == null) {
            return 0;
        }
        int changed = rewrite(em, de, de.getOldTreeName(), de.getTreeName());
        renameInRankings(em, de, de.getOldTreeName(), de.getTreeName());
        de.setOrigName(de.getName()); // a second save in the same session renames from here
        return changed;
    }

    /** The ranking elements of the connection that name the element by its old tree name (base, value element) name the new one. */
    static int renameInRankings(EntityManager em, DynamicElement de, String oldTreeName, String newTreeName) {
        if (de.getDimension() == null || de.getDimension().getConnection() == null || de.getDimension().getConnection().getId() == null) {
            return 0;
        }
        List<DynamicElement> rankings = em
                .createQuery("select e from DynamicElement e where e.type = :type and e.dimension.connection.id = :connectionId and e.id <> :id",
                        DynamicElement.class)
                .setParameter("type", com.proclos.colibriweb.entity.olap.DynamicType.RANKING)
                .setParameter("connectionId", de.getDimension().getConnection().getId()).setParameter("id", de.getId()).getResultList();
        int changed = 0;
        for (DynamicElement r : rankings) {
            RankingDefinition definition;
            try {
                definition = RankingDefinition.parse(r.getScript());
            } catch (IllegalArgumentException e) {
                continue;
            }
            boolean hit = false;
            if (r.getDimension() != null && java.util.Objects.equals(r.getDimension().getId(), de.getDimension().getId())
                    && oldTreeName.equals(definition.getBase())) {
                definition.setBase(newTreeName);
                hit = true;
            }
            String dimension = de.getDimension().getName();
            if (oldTreeName.equals(definition.getValues().get(dimension))) {
                definition.getValues().put(dimension, newTreeName);
                hit = true;
            }
            if (hit) {
                UndoRecorder.touch(r);
                r.setScript(definition.toXml());
                changed++;
            }
        }
        if (changed > 0) {
            log.info("Rename of dynamic element " + oldTreeName + " -> " + newTreeName + ": " + changed + " ranking elements rewritten");
        }
        return changed;
    }

    @SuppressWarnings("unchecked")
    static int rewrite(EntityManager em, DynamicElement de, String oldTreeName, String newTreeName) {
        String oldName = oldTreeName.substring(1); // the prefix is one character, in either form
        String like = "%" + DynamicElementReferences.likeEscape(DynamicElementReferences.xmlTextEscape(oldName)) + "%";
        List<Object[]> rows;
        if (de.getView() != null) {
            rows = em.createNativeQuery("select id, cast(xml_native as text) from component where id = :id and xml_native is not null")
                    .setParameter("id", de.getView().getId()).getResultList();
        } else {
            if (de.getDimension().getConnection() == null || de.getDimension().getConnection().getId() == null) {
                return 0;
            }
            rows = em.createNativeQuery("select id, cast(xml_native as text) from component where dtype in (:view, :chart) and connection_id = :c "
                    + "and xml_native is not null and cast(xml_native as text) like :like escape '\\'").setParameter("view", ComponentTypes.VIEW)
                    .setParameter("chart", ComponentTypes.DASHBOARDVIEW).setParameter("c", de.getDimension().getConnection().getId())
                    .setParameter("like", like).getResultList();
        }
        int changed = 0;
        for (Object[] r : rows) {
            long id = ((Number) r[0]).longValue();
            try {
                Element root = XMLUtil.stringTojdom((String) r[1]);
                if (rename(root, de.getDimension().getName(), oldTreeName, newTreeName) > 0) {
                    String xml = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true)).outputString(root);
                    UndoRecorder.touch(em.find(com.proclos.colibriweb.entity.olap.View.class, id));
                    em.createNativeQuery("update component set xml_native = cast(:xml as xml) where id = :id").setParameter("xml", xml).setParameter("id", id)
                            .executeUpdate();
                    changed++;
                }
            } catch (Exception e) {
                log.warn("Rename of dynamic element " + oldTreeName + " -> " + newTreeName + ": layout " + id + " not rewritten: " + e.getMessage(), e);
            }
        }
        if (changed > 0) {
            log.info("Rename of dynamic element " + oldTreeName + " -> " + newTreeName + " (dimension " + de.getDimension().getName() + "): " + changed
                    + " layouts rewritten");
        }
        return changed;
    }

    /** Renames the tree name in one layout; returns the number of segments renamed. */
    static int rename(Element view, String dimension, String oldTreeName, String newTreeName) {
        String old = LayoutRepair.normalized(oldTreeName);
        int count = 0;
        for (Element d : LayoutConversion.layoutDimensions(view)) {
            boolean own = dimension.equals(d.getAttributeValue("name"));
            if (own) {
                for (Element e : d.getChildren("e")) {
                    String renamed = renamePath(e.getText(), old, newTreeName);
                    if (renamed != null) {
                        e.setText(renamed);
                        count++;
                    }
                }
            }
            Element exps = d.getChild("expansions");
            if (exps == null) {
                continue;
            }
            for (Element x : exps.getChildren()) {
                if (own && x.getAttributeValue("name") != null && old.equals(LayoutRepair.normalized(x.getAttributeValue("name")))) {
                    x.setAttribute("name", newTreeName);
                    count++;
                }
                String path = x.getAttributeValue("path");
                String renamed = own && path != null ? renamePath(path, old, newTreeName) : null;
                if (renamed != null) {
                    x.setAttribute("path", renamed);
                    count++;
                }
                for (Element paths : x.getChildren("paths")) {
                    for (Element p : paths.getChildren("p")) {
                        String rp = renamePath(p.getText(), old, newTreeName);
                        if (rp != null) {
                            p.setText(rp);
                            count++;
                        }
                    }
                }
            }
        }
        return count;
    }

    /** The path with every segment equal (NFC) to {@code old} replaced, or null if none is. */
    private static String renamePath(String path, String old, String newTreeName) {
        String[] segments = PaloLibUtil.stringPathToStringArray(path);
        boolean hit = false;
        for (int i = 0; i < segments.length; i++) {
            if (old.equals(LayoutRepair.normalized(segments[i]))) {
                segments[i] = newTreeName;
                hit = true;
            }
        }
        return hit ? PaloLibUtil.pathArrayToString(segments) : null;
    }
}
