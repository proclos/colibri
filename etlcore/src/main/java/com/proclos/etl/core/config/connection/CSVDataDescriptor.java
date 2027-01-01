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

package com.proclos.etl.core.config.connection;

import java.nio.charset.StandardCharsets;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class CSVDataDescriptor {

	public enum AddFileNameColumn {
		none, name, path
	}

	private String encoding = StandardCharsets.UTF_8.name();
	private IAliasMap aliasMap;
	private boolean header = true;
	private AddFileNameColumn addFileNameColumn = AddFileNameColumn.none;
	private FileLocation location = null;
	private char delimiter = ';';
	private String readingQuote = "\"";
	private char escapeQuote;
	private SSLModes sslMode = SSLUtil.SSLModes.off;
	private int skip = 0;
	private int columns = 0;
	private int end = 0;
	private int start = 1;
	private String user;
	private String password;

	public String getEncoding() {
		return encoding;
	}

	public void setEncoding(String encoding) {
		this.encoding = encoding;
	}

	public IAliasMap getAliasMap() {
		return aliasMap;
	}

	public void setAliasMap(IAliasMap aliasMap) {
		this.aliasMap = aliasMap;
	}

	public boolean isHeader() {
		return header;
	}

	public void setHeader(boolean header) {
		this.header = header;
	}

	public AddFileNameColumn getAddFileNameColumn() {
		return addFileNameColumn;
	}

	public void setAddFileNameColumn(AddFileNameColumn addFileNameColumn) {
		this.addFileNameColumn = addFileNameColumn;
	}

	public FileLocation getLocation() {
		return location;
	}

	public void setLocation(FileLocation location) {
		this.location = location;
	}

	public char getDelimiter() {
		return delimiter;
	}

	public void setDelimiter(char delimiter) {
		this.delimiter = delimiter;
	}

	public String getReadingQuote() {
		return readingQuote;
	}

	public void setReadingQuote(String readingQuote) {
		this.readingQuote = readingQuote;
	}

	public char getEscapeQuote() {
		return escapeQuote;
	}

	public void setEscapeQuote(char escapeQuote) {
		this.escapeQuote = escapeQuote;
	}

	public SSLModes getSslMode() {
		return sslMode;
	}

	public void setSslMode(SSLModes sslMode) {
		this.sslMode = sslMode;
	}

	public int getSkip() {
		return skip;
	}

	public void setSkip(String skip) throws ConfigurationException {
		this.skip = convertToInt(skip);
	}

	public int getColumns() {
		return columns;
	}

	public void setColumns(String columns) throws ConfigurationException {
		this.columns = convertToInt(columns);
	}

	public int getEnd() {
		return end;
	}

	public void setEnd(String end) throws ConfigurationException {
		this.end = convertToInt(end);
	}

	public int getStart() {
		return start;
	}

	public void setStart(String start) throws ConfigurationException {
		this.start = convertToInt(start);
	}

	private int convertToInt(String in) throws ConfigurationException {
		try {
			return Integer.parseInt(in);
		} catch (NumberFormatException e) {
			throw new ConfigurationException("Parameter value " + in + " has to be numeric.", e);
		}
	}

	public String getUser() {
		return user;
	}

	public void setUser(String user) {
		this.user = user;
	}

	public String getPassword() {
		return password;
	}

	public void setPassword(String password) {
		this.password = password;
	}

}
