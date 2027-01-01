package com.proclos.colibriweb.system.migration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.colibriweb.olap.LayoutSlimming;
import com.proclos.colibriweb.system.IMigration;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;

/**
 * Slims the stored layouts of views and dashboard views by {@link LayoutSlimming}'s rule: the entries below a top-level
 * dynamic element that opens by itself (open levels, invisible or FORCED; not RESTRICTED) are removed with their
 * expansions, as the layout save leaves them out since 2026-10-23 (production-readiness B4, improvements 1.2). Real
 * selections stay. A dynamic element is found by the entry's dynId, else by name: the view's own (view-local) first,
 * then the global one of the dimension on the view's connection. Logged per view, committed per view.
 */
public class M34 implements IMigration {

    private static final Logger log = LogManager.getLogger(M34.class);

    private record Dynamic(boolean opensItself) {
    }

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            Map<Long, Dynamic> byId = new HashMap<>();
            Map<String, Dynamic> global = new HashMap<>(); // connection \u0001 dimension \u0001 name
            Map<String, Dynamic> local = new HashMap<>(); // view \u0001 dimension \u0001 name
            @SuppressWarnings("unchecked")
            List<Object[]> elements = manager.createNativeQuery("select de.id, de.name, md.name, md.connection_id, de.view_id, de.levelopen, de.visible, de.expansion "
                    + "from dynamicelement de join manageddimension md on md.id = de.dimension_id").getResultList();
            for (Object[] r : elements) {
                Dynamic d = new Dynamic(LayoutSlimming.opensItself(r[5] != null ? ((Number) r[5]).intValue() : null, (Boolean) r[6], (String) r[7]));
                byId.put(((Number) r[0]).longValue(), d);
                if (r[4] != null) {
                    local.put(r[4] + "\u0001" + r[2] + "\u0001" + r[1], d);
                } else if (r[3] != null) {
                    global.put(r[3] + "\u0001" + r[2] + "\u0001" + r[1], d);
                }
            }
            @SuppressWarnings("unchecked")
            List<Object[]> views = manager.createNativeQuery("select id, connection_id, name from component where dtype in (101, 111) and xml_native is not null "
                    + "and cast(xml_native as text) like '%\\\\%' order by id").getResultList();
            int slimmed = 0;
            long removed = 0;
            for (Object[] v : views) {
                long id = ((Number) v[0]).longValue();
                Object connection = v[1];
                String xml = (String) manager.createNativeQuery("select cast(xml_native as text) from component where id = :id").setParameter("id", id).getSingleResult();
                Element root = XMLUtil.stringTojdom(xml);
                int n = LayoutSlimming.slim(root, (dimension, entry) -> {
                    String dynId = entry.getAttributeValue("dynId");
                    Dynamic d = null;
                    if (dynId != null) {
                        try {
                            d = byId.get(Long.parseLong(dynId.trim()));
                        } catch (NumberFormatException e) {
                            // by name below
                        }
                    }
                    String name = LayoutSlimming.dynamicName(entry.getTextTrim());
                    if (d == null) {
                        d = local.get(id + "\u0001" + dimension + "\u0001" + name);
                    }
                    if (d == null && connection != null) {
                        d = global.get(connection + "\u0001" + dimension + "\u0001" + name);
                    }
                    return d != null && d.opensItself();
                });
                if (n > 0) {
                    String after = new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true)).outputString(root);
                    manager.createNativeQuery("update component set xml_native = cast(:xml as xml) where id = :id").setParameter("xml", after).setParameter("id", id)
                            .executeUpdate();
                    log.info("M34: view " + v[2] + " (" + id + "): " + n + " generated entries removed, " + xml.length() + " -> " + after.length() + " characters");
                    slimmed++;
                    removed += n;
                    // a transaction per view: all of them in one ran past the transaction timeout (240 s) on dev's copy;
                    // the rule is idempotent, so an interrupted run continues where it stopped
                    manager.getTransaction().commit();
                    manager.getTransaction().begin();
                }
            }
            log.info("M34: " + slimmed + " of " + views.size() + " layouts slimmed, " + removed + " entries removed");
            return true;
        } catch (Exception e) {
            log.error("M34 failed: " + e.getMessage(), e);
            return false;
        }
    }
}
