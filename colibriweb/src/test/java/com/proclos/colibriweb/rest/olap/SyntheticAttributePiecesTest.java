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

package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.AttributePiecePayload;

/** A synthetic attribute's pieces through the OLAP API: request to stored content XML and back. */
class SyntheticAttributePiecesTest {

    private static AttributePiecePayload piece(String attribute, String label, String in, String out) {
        AttributePiecePayload p = new AttributePiecePayload();
        p.attribute = attribute;
        p.label = label;
        p.dateInputFormat = in;
        p.dateOutputFormat = out;
        return p;
    }

    @Test
    void piecesSurviveTheContentXml() {
        String xml = DimensionResource.contentXml(List.of(piece(null, "Event", null, null), piece("From", null, "yyyy-MM-dd", "dd.MM.yyyy")));
        List<AttributePiecePayload> back = OlapDtoMapper.attributePieces(xml);
        assertEquals(2, back.size());
        assertNull(back.get(0).attribute, "the element's own name has no attribute");
        assertEquals("Event", back.get(0).label);
        assertEquals("From", back.get(1).attribute);
        assertEquals("yyyy-MM-dd", back.get(1).dateInputFormat);
        assertEquals("dd.MM.yyyy", back.get(1).dateOutputFormat);
    }

    @Test
    void refusesWhatTheAttributeCannotUse() {
        assertThrows(OlapApiException.class, () -> DimensionResource.contentXml(List.of()));
        assertThrows(OlapApiException.class, () -> DimensionResource.contentXml(List.of(piece("From", null, null, "dd.QQ"))));
    }
}
