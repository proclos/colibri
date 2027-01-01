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
import java.util.stream.Collectors;

import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;

import jakarta.persistence.EntityManager;

/**
 * What still refers to a dynamic element -- checked before deleting one, because nothing else
 * does: views silently stop showing it (the loader skips unresolvable elements) and composite /
 * "all the rest" elements silently lose that part. Shared by the JSF delete
 * ({@code DynamicElementList}) and the REST API.
 * <p>
 * Two kinds of reference:
 * <ul>
 * <li><b>Layouts</b> (views and dashboard chart views, i.e. {@code Component.xml}) selecting it:
 * {@code <e dynId="id">}, or -- the loader resolves by name first -- an {@code <e>} whose last
 * path segment is its tree name, under a {@code <dimension>} of the same name, in a layout of the
 * same connection.</li>
 * <li><b>Composite / all-the-rest elements</b> of the same dimension with a filter row naming it
 * by tree name ({@code value}) or by id ({@code attribute}), as DynamicElementCalculator matches them.</li>
 * </ul>
 */
public record DynamicElementReferences(List<Reference> layouts, List<Reference> dynamicElements) {

    public record Reference(Long id, String name, String kind) {
        @Override
        public String toString() {
            return kind + " '" + name + "' (" + id + ")";
        }
    }

    public static DynamicElementReferences find(EntityManager em, DynamicElement de) {
        List<Reference> elements = new ArrayList<>(composites(em, de));
        elements.addAll(rankings(em, de));
        return new DynamicElementReferences(layouts(em, de), elements);
    }

    public boolean isEmpty() {
        return layouts.isEmpty() && dynamicElements.isEmpty();
    }

    public List<Reference> all() {
        List<Reference> result = new ArrayList<>(layouts);
        result.addAll(dynamicElements);
        return result;
    }

    public String describe() {
        return all().stream().map(Reference::toString).collect(Collectors.joining(", "));
    }

    @SuppressWarnings("unchecked")
    private static List<Reference> layouts(EntityManager em, DynamicElement de) {
        String byId = "//e[@dynId=\"" + de.getId() + "\"]";
        String treeName = de.getTreeName();
        String byName = "//dimension[@name=" + xpathLiteral(de.getDimension().getName()) + "]/e[text()=" + xpathLiteral(treeName)
                + " or substring(text(), string-length(text()) - " + treeName.length() + ") = " + xpathLiteral("\\" + treeName) + "]";
        // XPath over every stored layout took ~8.6 s on the dev database (some layouts hold thousands of
        // elements); a plain text LIKE prefilter first cuts that to under a second. The dynId branch is not
        // restricted by connection: ids are unique, and some dashboard charts carry no connection_id.
        List<Object[]> rows = em.createNativeQuery("select c.id, c.name, c.dtype from component c where c.dtype in (:view, :chart) "
                + "and c.xml_native is not null and ((cast(c.xml_native as text) like :idLike and xpath_exists(cast(:byId as text), c.xml_native)) "
                + "or (c.connection_id = :connectionId and cast(c.xml_native as text) like :nameLike escape '\\' "
                + "and xpath_exists(cast(:byName as text), c.xml_native))) order by c.name")
                .setParameter("view", ComponentTypes.VIEW).setParameter("chart", ComponentTypes.DASHBOARDVIEW)
                .setParameter("idLike", "%dynId=\"" + de.getId() + "\"%").setParameter("byId", byId)
                .setParameter("nameLike", "%" + likeEscape(xmlTextEscape(treeName)) + "%").setParameter("byName", byName)
                .setParameter("connectionId", de.getDimension().getConnection().getId()).getResultList();
        List<Reference> result = new ArrayList<>();
        for (Object[] r : rows) {
            int dType = ((Number) r[2]).intValue();
            result.add(new Reference(((Number) r[0]).longValue(), (String) r[1], dType == ComponentTypes.VIEW ? "view" : "dashboard chart"));
        }
        return result;
    }

    private static List<Reference> composites(EntityManager em, DynamicElement de) {
        return em
                .createQuery("select distinct ea.element from ElementAccess ea where ea.element.dimension.id = :dimensionId "
                        + "and ea.element.id <> :id and ea.element.type in :types and (ea.value = :treeName or ea.attribute = :idString)",
                        DynamicElement.class)
                .setParameter("dimensionId", de.getDimension().getId()).setParameter("id", de.getId())
                .setParameter("types", List.of(DynamicType.COMPOSITION, DynamicType.ALL_THE_REST)).setParameter("treeName", de.getTreeName())
                .setParameter("idString", String.valueOf(de.getId())).getResultList().stream()
                .map(e -> new Reference(e.getId(), e.getName(), "dynamic element")).toList();
    }

    /** The ranking elements of the connection that name it: as their base (same dimension) or as the element their value is read at. */
    static List<Reference> rankings(EntityManager em, DynamicElement de) {
        List<DynamicElement> rankings = em
                .createQuery("select e from DynamicElement e where e.type = :type and e.dimension.connection.id = :connectionId and e.id <> :id",
                        DynamicElement.class)
                .setParameter("type", DynamicType.RANKING).setParameter("connectionId", de.getDimension().getConnection().getId())
                .setParameter("id", de.getId()).getResultList();
        return rankings.stream().filter(r -> namesInRanking(r, de)).map(r -> new Reference(r.getId(), r.getName(), "dynamic element")).toList();
    }

    /** Whether the ranking element names {@code de}: as base in the same dimension, or as the value element of de's dimension. */
    static boolean namesInRanking(DynamicElement ranking, DynamicElement de) {
        RankingDefinition definition;
        try {
            definition = RankingDefinition.parse(ranking.getScript());
        } catch (IllegalArgumentException e) {
            return false;
        }
        String treeName = de.getTreeName();
        boolean sameDimension = ranking.getDimension() != null && de.getDimension() != null
                && java.util.Objects.equals(ranking.getDimension().getId(), de.getDimension().getId());
        return (sameDimension && treeName.equals(definition.getBase()))
                || (de.getDimension() != null && treeName.equals(definition.getValues().get(de.getDimension().getName())));
    }

    /** How the name appears inside serialized XML text content. */
    static String xmlTextEscape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String likeEscape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** XPath 1.0 has no escapes: quote with whichever quote the value lacks, or concat() the pieces. */
    static String xpathLiteral(String value) {
        if (!value.contains("\"")) {
            return "\"" + value + "\"";
        }
        if (!value.contains("'")) {
            return "'" + value + "'";
        }
        return "concat(\"" + value.replace("\"", "\", '\"', \"") + "\")";
    }
}
