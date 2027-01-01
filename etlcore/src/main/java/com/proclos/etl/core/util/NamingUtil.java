/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.util;

public class NamingUtil {

	public static String escapeValue(String value) {
		// KAIS: return the value between single quotes and replace all single quotes with \'
		return ("'" + value.replaceAll("\'", "\'\'") + "'");
	}

	public static String escape(String name, String quote) {
		return (quote + name.replaceAll(quote, "") + quote);
	}

	public static String escape(String name) {
		return escape(name, "\"");
	}

	public static String internal(String name) {
		return (internalPrefix() + name);
	}

	public static String internalPrefix() {
		return "#";
	}

	public static String hiddenInternalPrefix() {
		return "_#";
	}

	public static String internalKeyName() {
		return internalPrefix() + "id";
	}

	public static String spaceValue() {
		return internalPrefix() + "space";
	}

	public static String skipColumn() {
		return internalPrefix() + "skipColumn";
	}

	public static String defaultValue() {
		return internalPrefix() + "default";
	}

	/*
	 * public static String AllValue() { return "*"; }
	 */

	public static String reduceLength(String str) {
		return str.substring(0, Math.min(str.length(), 500));
	}

	public static String removeAxis2IllegalCharacters(String orig) {
		if (orig == null) {
			return "";
		}

		char[] chars = orig.toCharArray();

		StringBuffer strBuf = new StringBuffer();
		for (int i = 0; i < chars.length; i++) {
			if (chars[i] != 0) {
				strBuf.append(chars[i]);
			}
		}
		return strBuf.toString();
	}

	public static String removeIllegalWhiteSpaces(String line) {
		if (line == null)
			return "";

		char[] messageChars = line.toCharArray();
		StringBuilder editedMessage = new StringBuilder();
		String allowedChars = "^\"�!�$%&/\\\n*-(){}[]<>@�=?#':;,|\t ";
		for (Character c : messageChars) {
			if (Character.isLetterOrDigit(c) || allowedChars.indexOf(c) != -1) {// is letter should allow ��� or other Uni-code chars
				editedMessage.append(c);
			}
		}

		return editedMessage.toString();
	}

	private static String getGeneratedElementNamePrefix() {
		return ":";
	}

	public static String getElementnameParent() {
		return getGeneratedElementNamePrefix() + "parent";
	}

	public static String getElementnameChild() {
		return getGeneratedElementNamePrefix() + "child";
	}

	public static String getElementnameElement() {
		return getGeneratedElementNamePrefix() + "element";
	}

	public static String getElementnamePosition() {
		return getGeneratedElementNamePrefix() + "position";
	}

	public static String getElementnameWeight() {
		return getGeneratedElementNamePrefix() + "weight";
	}

	public static String getElementnameType() {
		return getGeneratedElementNamePrefix() + "type";
	}

	public static String getElementnameLevel() {
		return getGeneratedElementNamePrefix() + "level";
	}

	public static String getElementnameNodeType() {
		return getGeneratedElementNamePrefix() + "nodetype";
	}

	public static String project_prefix = "p";
	public static String group_prefix = "g";
	public static String username = "username";
	public static String password = "password";
	public static String olapsession = "olapsession";
	public static String etlsession = "etlsession";

}
