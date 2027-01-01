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

package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttributeManager;
import com.proclos.joc.IElement;

import jakarta.persistence.EntityManager;

/**
 * Composite attributes ({@link ManagedAttribute}) outside the View editor: evaluated against a plain OLAP dimension for
 * the REST API and the MCP tools, and the Views and dashboard charts that show one (a stored layout names it by
 * {@code attributeId} on its dimension).
 */
public final class CompositeAttributes {

    private CompositeAttributes() {
    }

    /** A View or dashboard chart whose layout shows the attribute. */
    public record Reference(Long id, String name, String kind) {
        @Override
        public String toString() {
            return kind + " '" + name + "' (" + id + ")";
        }
    }

    /**
     * The attribute as a View evaluates it, on {@code dimension} (an OLAP dimension: its attributes give the pieces' values).
     * The pieces are read from the stored XML directly; {@link ManagedAttribute#getValueList()} would also ask the OLAP
     * server for the dimension's attributes once per piece, for the attribute panel's selectors.
     */
    public static SyntheticAttribute evaluable(ManagedAttribute attribute, IAttributeManager dimension) {
        return new SyntheticAttribute(attribute.getId(), attribute.getName(), pieces(attribute.getXml()), dimension,
                Boolean.TRUE.equals(attribute.getMultiColumn()), attribute.getDelimiter());
    }

    /** The pieces of a stored content XML; an empty item is the element's own name. */
    public static List<AttributePiece> pieces(String xml) {
        List<AttributePiece> pieces = new ArrayList<>();
        if (xml == null || xml.isBlank()) {
            pieces.add(new AttributePiece()); // as ManagedAttribute without content: the element's name
            return pieces;
        }
        try {
            int index = 0;
            for (Element item : XMLUtil.stringTojdom(xml).getChildren("item")) {
                AttributePiece p = new AttributePiece(item.getTextTrim().isEmpty() ? null : item.getTextTrim());
                p.setId(index++);
                p.setLabel(item.getAttributeValue("label"));
                p.setDateInputFormat(item.getAttributeValue("dateInputFormat"));
                p.setDateOutputFormat(item.getAttributeValue("dateOutputFormat"));
                pieces.add(p);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("The attribute's content XML is not readable: " + e.getMessage(), e);
        }
        return pieces;
    }

    /** The column headers of a multi-column attribute, one per piece (a piece without label: the dimension's name). */
    public static List<String> columns(SyntheticAttribute attribute) {
        return attribute.isMultiColumn() ? attribute.getAttributeDisplayList() : List.of(attribute.getName());
    }

    /** What a View shows for the element: one value per column (one only, unless multi-column); "" where a piece has none. */
    public static List<String> values(SyntheticAttribute attribute, IElement element) {
        if (attribute.isMultiColumn()) {
            return attribute.evaluateList(element).stream().map(v -> v == null ? "" : v).toList();
        }
        Object v = attribute.evaluate(element, false);
        return List.of(v == null ? "" : v.toString());
    }

    /** The Views and dashboard charts whose stored layout shows the attribute. */
    @SuppressWarnings("unchecked")
    public static List<Reference> references(EntityManager em, ManagedAttribute attribute) {
        String id = String.valueOf(attribute.getId());
        List<Object[]> rows = em.createNativeQuery("select c.id, c.name, c.dtype from component c where c.dtype in (:view, :chart) "
                + "and c.xml_native is not null and cast(c.xml_native as text) like :like "
                + "and xpath_exists(cast(:xpath as text), c.xml_native) order by c.name")
                .setParameter("view", ComponentTypes.VIEW).setParameter("chart", ComponentTypes.DASHBOARDVIEW)
                .setParameter("like", "%attributeId=\"" + id + "\"%").setParameter("xpath", "//dimension[@attributeId=\"" + id + "\"]")
                .getResultList();
        List<Reference> result = new ArrayList<>();
        for (Object[] r : rows) {
            int dType = ((Number) r[2]).intValue();
            result.add(new Reference(((Number) r[0]).longValue(), (String) r[1], dType == ComponentTypes.VIEW ? "view" : "dashboard chart"));
        }
        return result;
    }

    /** Deletes the attribute; a View that shows it shows the element names instead. The caller checks rights and references. */
    public static void remove(EntityManager em, ManagedAttribute attribute) {
        if (attribute.getDimension() != null) {
            attribute.getDimension().getSyntheticAttributes().remove(attribute);
        }
        em.remove(attribute);
    }
}
