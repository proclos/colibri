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

package com.proclos.etl.core.config;

public class XSDColumnConfiguration {
	private String name;
	private String type;
	private String attribute;
	private String input;
	private String xpath;
	private boolean isConstantInput;
	private boolean skipEmpty;
	private boolean isAlwaysGenerate;

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getType() {
		return type;
	}

	public void setType(String type) {
		this.type = type;
	}

	public String getAttribute() {
		return attribute;
	}

	public void setAttribute(String attribute) {
		this.attribute = attribute;
	}

	public String getInput() {
		return input;
	}

	public void setInput(String input) {
		this.input = input;
	}

	public boolean isConstantInput() {
		return isConstantInput;
	}

	public void setConstantInput(boolean isConstantInput) {
		this.isConstantInput = isConstantInput;
	}

	public String getXpath() {
		return xpath;
	}

	public void setXpath(String xpath) {
		this.xpath = xpath;
	}

	public boolean isAlwaysGenerate() {
		return isAlwaysGenerate;
	}

	public void setAlwaysGenerate(boolean isAlwaysGenerate) {
		this.isAlwaysGenerate = isAlwaysGenerate;
	}

	/** Whether an empty value is left out, as a missing one is. */
	public boolean isSkipEmpty() {
		return skipEmpty;
	}

	public void setSkipEmpty(boolean skipEmpty) {
		this.skipEmpty = skipEmpty;
	}

	/** Whether this column's value is not written. */
	public boolean isSkipped(Object value) {
		return value == null || skipEmpty && value.toString().isEmpty();
	}
}
