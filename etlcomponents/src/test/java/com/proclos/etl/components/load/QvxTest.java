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

package com.proclos.etl.components.load;

import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The load Qvx: the header, and the records byte by byte. */
class QvxTest {

	private static void check(String name, String encoding) throws Exception {
		TestProject p = new TestProject(name, TestProject.h2("db", name), table("None", "a"),
				"<extract name=\"S\" type=\"Relational\"><connection nameref=\"db\"/><query>select 'Größe &amp; \"x\"' as \"Maß\", 1 as \"i\", cast(2.5 as double) as \"d\", cast(-3.25 as decimal(10,2)) as \"n\" union all select null, null, null, null order by 2 desc nulls last</query></extract>",
				"<connection name=\"Out\" type=\"QvxFile\"><database>" + name + ".qvx</database>" + encoding + "</connection>",
				"<load name=\"L\" type=\"Qvx\"><connection nameref=\"Out\"/><source nameref=\"S\"/><table>Umsätze</table></load>");
		p.run("loads.L");
		p.run("loads.L"); // replaces the file
		byte[] content = Files.readAllBytes(Path.of("etl-tests", name + ".qvx"));
		int end = 0;
		while (content[end] != 0) {
			end++;
		}
		Element header = new SAXBuilder().build(new StringReader(new String(content, 0, end, StandardCharsets.UTF_8).strip())).getRootElement();
		assertEquals("Umsätze", header.getChildText("TableName"));
		List<String> fields = header.getChild("Fields").getChildren("QvxFieldHeader").stream().map(f -> f.getChildText("FieldName") + " " + f.getChildText("Type") + " " + f.getChildText("ByteWidth")).toList();
		assertEquals(List.of("Maß QVX_TEXT 0", "i QVX_IEEE_REAL 8", "d QVX_IEEE_REAL 8", "n QVX_IEEE_REAL 8"), fields);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream expected = new DataOutputStream(bytes);
		expected.write(0x1e);
		expected.write(0);
		expected.write("Größe & \"x\"".getBytes(StandardCharsets.UTF_8));
		expected.write(0);
		for (double number : new double[] { 1, 2.5, -3.25 }) {
			expected.write(0);
			expected.writeDouble(number);
		}
		expected.write(new byte[] { 0x1e, 1, 1, 1, 1, 0x1c });
		assertArrayEquals(bytes.toByteArray(), Arrays.copyOfRange(content, end + 1, content.length));
	}

	@Test
	void recordsAndHeader() throws Exception {
		check("qvx-default", "");
		check("qvx-latin", "<encoding>ISO-8859-1</encoding>");
	}
}
