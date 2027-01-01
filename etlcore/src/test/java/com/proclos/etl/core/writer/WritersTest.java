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

package com.proclos.etl.core.writer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.Rows;

class WritersTest {

	@TempDir
	Path dir;

	private static Rows rows(Object... values) throws Exception {
		return new Rows("name", Arrays.stream(values).map(v -> new Object[] { v }).toArray(Object[][]::new));
	}

	private String json(String former, Object... values) throws Exception {
		StringWriter out = new StringWriter();
		if (former == null) {
			new JsonWriter(out).write(rows(values));
		} else {
			Path file = Files.writeString(dir.resolve("former.json"), former, StandardCharsets.ISO_8859_1);
			new JsonWriter(out, file.toString(), "ISO-8859-1").write(rows(values));
		}
		return out.toString();
	}

	private static String names(String json) {
		return String.join(",", new JSONObject(json).getJSONArray("data").toList().stream().map(o -> String.valueOf(((java.util.Map<?, ?>) o).get("name"))).toList());
	}

	@Test
	void jsonAppends() throws Exception {
		String first = json(null, "ä", "b\"");
		assertEquals("ä,b\"", names(first));
		assertEquals("ä,b\",c", names(json(first, "c")));
		assertEquals("ä,b\"", names(json(first)));
		// to a file without rows
		assertEquals("c", names(json(json(null), "c")));
	}

	@Test
	void xmlWithColumnNamesAsTags() throws Exception {
		StringWriter out = new StringWriter();
		XMLWriter writer = new XMLWriter(out, "UTF-8");
		writer.setColumnNameAsTagName(true);
		writer.write(rows("5 $ \\ <1>"));
		assertTrue(out.toString().contains("<name>5 $ \\ &lt;1&gt;</name>"), out.toString());
	}

	@Test
	void qvxNumbersKeepTheirDigits() throws Exception {
		Path file = dir.resolve("out.qvx");
		Rows source = new Rows("amount", new Object[] { 123456789.12 }, new Object[] { 1e-30 }, new Object[] { null });
		Column column = (Column) ((Row) source.current()).getColumn(0);
		column.setValueType(Double.class);
		QvxDefaultWriter writer = new QvxDefaultWriter(Files.newBufferedWriter(file), file.toString());
		writer.setTableName("T");
		writer.write(source);
		byte[] content = Files.readAllBytes(file);
		int start = 0;
		while (content[start] != 0) { // the header ends with a zero byte
			start++;
		}
		ByteBuffer data = ByteBuffer.wrap(content, start + 1, content.length - start - 1);
		assertEquals(0x1e, data.get());
		assertEquals(0, data.get());
		assertEquals(123456789.12, data.getDouble());
		assertEquals(0x1e, data.get());
		assertEquals(0, data.get());
		assertEquals(1e-30, data.getDouble());
		assertEquals(0x1e, data.get());
		assertEquals(1, data.get()); // no value
		assertEquals(0x1c, data.get());
	}
}
