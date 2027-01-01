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

import java.io.StringWriter;

/** Text in memory up to a number of characters. More than that fails with a reason, before the server runs out of memory. */
public class LimitedStringWriter extends StringWriter {

	private final int max;

	public LimitedStringWriter(int max) {
		this.max = max;
	}

	private void check(int more) {
		if (more > max - getBuffer().length()) {
			throw new IllegalStateException("The result has more than " + max + " characters, too many to keep in memory. Ask for fewer rows, or read it as a stream.");
		}
	}

	@Override
	public void write(int c) {
		check(1);
		super.write(c);
	}

	@Override
	public void write(char[] chars, int offset, int length) {
		check(length);
		super.write(chars, offset, length);
	}

	@Override
	public void write(String text) {
		check(text.length());
		super.write(text);
	}

	@Override
	public void write(String text, int offset, int length) {
		check(length);
		super.write(text, offset, length);
	}
}
