/*
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 */

package com.proclos.colibriweb.system.migration;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.system.IMigration;
import com.proclos.etl.components.config.extract.CubeExtractConfigurator;
import com.proclos.etl.components.config.extract.DimensionExtractConfigurator;
import com.proclos.etl.components.config.transform.TreeViewConfigurator;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;

/**
 * Dimension filter, blocks (2026-10): the conditions of a dimension filter stand in {@code conditions} elements
 * (one per block) instead of directly under {@code dimension} (OLAP extracts) or {@code query} (tree transforms).
 * The configurators convert the old notation whenever a component is loaded or run
 * ({@code IConfigurator.convertXml}); this converts what is stored, so that the database holds one notation. It
 * runs each stored extract and tree transform that has conditions through its configurator's conversion and saves
 * the ones that changed. The component history is left as it is; it is converted when a version is restored.
 * <p>
 * Idempotent: a converted component does not change again.
 */
public class M29 implements IMigration {

    private static final Logger log = LogManager.getLogger(M29.class);

    /** Component type (registry name) to the configurator that knows its notation. Loads share the names Cube and Dimension, hence the kind in the query. */
    private static final Map<String, Supplier<IConfigurator>> CONVERTERS = Map.of("Dimension", DimensionExtractConfigurator::new, "Cube",
            CubeExtractConfigurator::new, "CubeSlice", CubeExtractConfigurator::new, "TreeView", TreeViewConfigurator::new, "TreeNodes",
            TreeViewConfigurator::new);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = manager.createNativeQuery("select id, type, cast(xml_native as text) from component where dtype in (" + ComponentTypes.EXTRACT + ", "
                    + ComponentTypes.TRANSFORM + ") and type in ('Dimension', 'Cube', 'CubeSlice', 'TreeView', 'TreeNodes') "
                    + "and cast(xml_native as text) like '%<condition %'").getResultList();
            int converted = 0;
            for (Object[] row : rows) {
                String xml = (String) row[2];
                Element root = XMLUtil.stringTojdom(xml);
                String before = toString(root);
                String after = toString(CONVERTERS.get((String) row[1]).get().convertXml(root));
                if (!after.equals(before)) {
                    manager.createNativeQuery("update component set xml_native = cast(:xml as xml) where id = :id").setParameter("xml", after)
                            .setParameter("id", ((Number) row[0]).longValue()).executeUpdate();
                    converted++;
                }
            }
            log.info("M29: " + converted + " of " + rows.size() + " components with dimension filter conditions converted to the conditions notation");
            return true;
        } catch (Exception e) {
            log.error("M29 failed: " + e.getMessage(), e);
            return false;
        }
    }

    /** The element alone, as the editor stores a component: pretty printed, without XML declaration. */
    private static String toString(Element root) {
        return new XMLOutputter(Format.getPrettyFormat()).outputString(root);
    }
}
