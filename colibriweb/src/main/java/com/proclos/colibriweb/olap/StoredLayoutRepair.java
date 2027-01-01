package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;

/**
 * {@link LayoutRepair} over the stored layouts of views and dashboard views ({@code component.xml_native}): for system
 * migration M41 (all of them) and after a project import (the project's, whose dynIds are the source installation's).
 * The dynamic elements are read once with plain SQL; each changed layout is written back with SQL as well.
 */
public final class StoredLayoutRepair {

    private static final Logger log = LogManager.getLogger(StoredLayoutRepair.class);

    private record Dynamic(long id, long connection, String dimension, Long view, String treeName) {
    }

    private final Map<Long, Dynamic> byId = new HashMap<>();
    private final Map<String, List<Dynamic>> byName = new HashMap<>(); // connection \u0001 dimension \u0001 tree name

    @SuppressWarnings("unchecked")
    private StoredLayoutRepair(EntityManager manager) {
        this((List<Object[]>) manager.createNativeQuery("select de.id, de.name, md.name, md.connection_id, de.view_id "
                + "from dynamicelement de join manageddimension md on md.id = de.dimension_id where md.connection_id is not null").getResultList());
    }

    /** From rows of id, name, dimension name, connection id, view id (null for a global element). */
    StoredLayoutRepair(List<Object[]> rows) {
        for (Object[] r : rows) {
            Long view = r[4] != null ? ((Number) r[4]).longValue() : null;
            // DynamicElement.getTreeName: the view-local prefix for a view's own, the global one else; the name trimmed
            String name = r[1] != null ? ((String) r[1]).trim() : "!Unnamed!";
            String treeName = LayoutRepair.normalized((view != null ? DimensionMetadataUtil.SYNPREFIX : DimensionMetadataUtil.DYNPREFIX) + name);
            Dynamic d = new Dynamic(((Number) r[0]).longValue(), ((Number) r[3]).longValue(), (String) r[2], view, treeName);
            byId.put(d.id(), d);
            byName.computeIfAbsent(key(d.connection(), d.dimension(), treeName), k -> new ArrayList<>()).add(d);
        }
    }

    private static String key(long connection, String dimension, String treeName) {
        return connection + "\u0001" + dimension + "\u0001" + treeName;
    }

    LayoutRepair.DynamicElements forView(long viewId, Long connection) {
        return new LayoutRepair.DynamicElements() {
            @Override
            public boolean usable(String dimension, long id) {
                Dynamic d = byId.get(id);
                return d != null && connection != null && d.connection() == connection && d.dimension().equals(dimension)
                        && (d.view() == null || d.view() == viewId);
            }

            @Override
            public List<Long> byTreeName(String dimension, String treeName) {
                if (connection == null) {
                    return List.of();
                }
                return byName.getOrDefault(key(connection, dimension, treeName), List.of()).stream()
                        .filter(d -> d.view() == null || Objects.equals(d.view(), viewId)).map(Dynamic::id).toList();
            }
        };
    }

    /**
     * Repairs the layouts of the given project's views and dashboard views, or of all when {@code projectId} is null.
     * {@code commitEach}: commit after every changed layout (the migration: all of them in one transaction ran past the
     * transaction timeout in M34); otherwise the caller's transaction holds the changes.
     */
    public static LayoutRepair.Result run(EntityManager manager, Long projectId, String logPrefix, boolean commitEach) throws Exception {
        StoredLayoutRepair repair = new StoredLayoutRepair(manager);
        String where = "dtype in (101, 111) and xml_native is not null" + (projectId != null ? " and project_id = :p" : "");
        var query = manager.createNativeQuery("select id, connection_id, name from component where " + where + " order by id");
        if (projectId != null) {
            query.setParameter("p", projectId);
        }
        @SuppressWarnings("unchecked")
        List<Object[]> views = query.getResultList();
        LayoutRepair.Result total = new LayoutRepair.Result();
        int changed = 0;
        for (Object[] v : views) {
            long id = ((Number) v[0]).longValue();
            Long connection = v[1] != null ? ((Number) v[1]).longValue() : null;
            String xml = (String) manager.createNativeQuery("select cast(xml_native as text) from component where id = :id").setParameter("id", id).getSingleResult();
            Element root = XMLUtil.stringTojdom(xml);
            LayoutRepair.Result r = LayoutRepair.repair(root, repair.forView(id, connection));
            if (!r.changed()) {
                continue;
            }
            String after = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true)).outputString(root);
            manager.createNativeQuery("update component set xml_native = cast(:xml as xml) where id = :id").setParameter("xml", after).setParameter("id", id)
                    .executeUpdate();
            log.info(logPrefix + ": view " + v[2] + " (" + id + "): " + r + ", " + xml.length() + " -> " + after.length() + " characters");
            total.add(r);
            changed++;
            if (commitEach) {
                manager.getTransaction().commit();
                manager.getTransaction().begin();
            }
        }
        log.info(logPrefix + ": " + changed + " of " + views.size() + " layouts repaired: " + total);
        return total;
    }
}
