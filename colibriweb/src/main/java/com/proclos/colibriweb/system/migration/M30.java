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

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.output.Format;

import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.system.IMigration;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;

/**
 * Composite attributes without literal text (2026-10): the pieces of a composite attribute are attributes only.
 * This converts the stored definitions ({@link ManagedAttribute#dropTextPieces}): text pieces and the pieces' type
 * are removed, and where the text pieces were the separator of a one-text label that has no delimiter of its own,
 * the separator becomes the delimiter. A label whose text pieces differed, or stood between some attributes
 * only, gets the most frequent one between all its attributes; those attributes are listed in the log.
 * <p>
 * Idempotent: a converted attribute has no typed pieces and is not selected again.
 */
public class M30 implements IMigration {

    private static final Logger log = LogManager.getLogger(M30.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = manager.createNativeQuery("select id, name, xml, multicolumn, delimiter from managedattribute where xml like '%<item type=%'")
                    .getResultList();
            int withText = 0;
            List<String> changedLabels = new ArrayList<>();
            for (Object[] row : rows) {
                long id = ((Number) row[0]).longValue();
                Element content = XMLUtil.stringTojdom((String) row[2]);
                boolean multiColumn = Boolean.TRUE.equals(row[3]);
                String delimiter = (String) row[4];
                int items = content.getChildren("item").size();
                long texts = content.getChildren("item").stream().filter(i -> "text".equals(i.getAttributeValue("type")) && !i.getTextTrim().isEmpty()).count();
                long distinct = content.getChildren("item").stream().filter(i -> "text".equals(i.getAttributeValue("type")) && !i.getTextTrim().isEmpty())
                        .map(Element::getTextTrim).distinct().count();
                String converted = ManagedAttribute.dropTextPieces(content, multiColumn, delimiter);
                int pieces = content.getChildren("item").size();
                if (pieces < items) {
                    withText++;
                }
                // a one-text label whose separators were not the same one between all its pieces, or stood next to a delimiter of its own
                if (!multiColumn && texts > 0 && (distinct > 1 || texts != pieces - 1 || (delimiter != null && !delimiter.isBlank()))) {
                    changedLabels.add(id + " \"" + row[1] + "\"");
                }
                manager.createNativeQuery("update managedattribute set xml = :xml, delimiter = :delimiter where id = :id")
                        .setParameter("xml", XMLUtil.jdomToString(content, Format.getPrettyFormat().setOmitDeclaration(true))).setParameter("delimiter", converted)
                        .setParameter("id", id).executeUpdate();
            }
            log.info("M30: " + rows.size() + " composite attributes converted to pieces without type, " + withText + " of them had literal text pieces");
            if (!changedLabels.isEmpty()) {
                log.warn("M30: these composite attributes had separators that one delimiter cannot reproduce exactly; check their labels: "
                        + String.join(", ", changedLabels));
            }
            return true;
        } catch (Exception e) {
            log.error("M30 failed: " + e.getMessage(), e);
            return false;
        }
    }
}
