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

package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

/** select of query_cells and rank_elements: one name or a list, as models give them (demo installation test 2026-12-04). */
class SelectArgumentTest {

    private static Map<String, Object> select(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }

    @Test
    void queryCellsTakesANameOrAList() {
        assertEquals(Map.of("Years", List.of("2023"), "Measures", List.of("Sales", "Units")),
                KjubMcpTools.selectLists(select("Years", "2023", "Measures", List.of("Sales", "Units"))));
        assertEquals(Map.of("Years", List.of("2023")), KjubMcpTools.selectLists(select("Years", 2023)), "a year as a number");
        assertEquals(Map.of(), KjubMcpTools.selectLists(null));
    }

    @Test
    void rankElementsTakesOneNameAlsoAsAList() {
        assertEquals(Map.of("Years", "2025", "Datatypes", "Actual"),
                KjubMcpTools.selectSingles(select("Years", List.of("2025"), "Datatypes", "Actual")));
        ToolCallException e = assertThrows(ToolCallException.class, () -> KjubMcpTools.selectSingles(select("Years", List.of("2024", "2025"))));
        assertTrue(e.getMessage().contains("give one element for Years"), e.getMessage());
    }

    @Test
    void anythingElseIsNamed() {
        ToolCallException e = assertThrows(ToolCallException.class, () -> KjubMcpTools.selectLists(select("Years", Map.of("name", "2025"))));
        assertEquals("select: Years needs element names (a text or a list of texts), not an object.", e.getMessage());
    }
}
