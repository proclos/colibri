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

package com.proclos.etl.components.connection.processor;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import com.proclos.etl.components.common.JsonQuery;
import com.proclos.etl.components.common.JsonQuery.QueryTree;
import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.Processor;

public class JsonProcessor extends Processor {

	private static final Logger log = LogManager.getLogger(JsonProcessor.class);

	private Row row;
	private int count;
	private List<List<String>> data;

	private Iterator<List<String>> dataIterator;

	private InputStream inputStream;
	private QueryTree queryTree;
	private IAliasMap aliasMap;
	private String fileEncoding;

	public JsonProcessor(InputStream inputStream, QueryTree queryTree, IAliasMap aliasMap, String fileEncoding, int size) throws ComponentRuntimeException {
		this.setLastRow(size);
		this.inputStream = inputStream;
		this.queryTree = queryTree;
		this.aliasMap = aliasMap;
		this.fileEncoding = fileEncoding;
	}

	private List<List<String>> joinData(List<String> line, List<List<String>> block) {
		List<List<String>> data = new ArrayList<List<String>>();
		for (List<String> blockLine : block) {
			List<String> resultLine = new ArrayList<String>();
			resultLine.addAll(line);
			resultLine.addAll(blockLine);
			data.add(resultLine);
		}
		return data;
	}

	/** What a subquery's level finds in an entry: a JSONPath, or the names of nested objects separated by dots; null if it isn't there. */
	private static Object getInnerLevel(Object entry, String level) {
		if (level.startsWith("$") || level.contains("[")) {
			try {
				return entry != null ? JsonPath.read(entry, level) : null;
			} catch (PathNotFoundException e) { // this entry doesn't have it
				return null;
			}
		}
		Object result = entry;
		for (String name : level.split("\\.")) {
			result = result instanceof Map<?, ?> map ? map.get(name) : null;
		}
		return result;
	}

	/** A path that can't be read fails the extract; a field that an entry doesn't have is only empty. */
	private static void checkPaths(QueryTree query) throws ComponentRuntimeException {
		for (String field : query.getFields()) {
			try {
				JsonPath.compile(field);
			} catch (Exception e) {
				throw new ComponentRuntimeException("Field " + field + " is not a valid JSONPath: " + Errors.describe(e), e);
			}
		}
		if (query.getSubquery() != null) {
			checkPaths(query.getSubquery());
		}
	}

	private List<List<String>> getDataPerLevel(List<?> levelElements, QueryTree queryTree) {
		// set the data
		List<List<String>> data = new ArrayList<List<String>>();
		for (int i = 0; i < levelElements.size(); i++) {
			List<String> inputRow = new ArrayList<>();
			for (int j = 0; j < queryTree.getFields().size(); j++) {
				Object obj;
				try {
					obj = JsonPath.read(levelElements.get(i), queryTree.getFields().get(j));
				} catch (PathNotFoundException e) { // this entry doesn't have the field
					inputRow.add("");
					continue;
				}
				if (queryTree.getFields().size() == 1 && obj instanceof List<?>) { // explode array data in case of only a single field
					List<?> array = (List<?>) obj;
					for (Object o : array) {
						data.add(new ArrayList<>(Collections.singletonList(o != null ? o.toString() : null)));
					}
					continue; // a subquery is not read then
				}
				inputRow.add(obj != null ? obj.toString() : null);
			}
			if (!inputRow.isEmpty()) {
				if (queryTree.getSubquery() != null) {
					QueryTree newQuery = queryTree.getSubquery();
					Object newLevelElements = getInnerLevel(levelElements.get(i), newQuery.getLevel());
					if (newLevelElements instanceof List<?>) {
						data.addAll(joinData(inputRow, getDataPerLevel((List<?>) newLevelElements, newQuery)));
					} else {
						data.add(inputRow);
					}
				} else {
					data.add(inputRow);
				}
			}
			if (getLastRow() != 0 && data.size() >= getLastRow())
				break;
		}
		return data;
	}

	/**
	 * read ALL the data and store it in the processor. All the data is stored once because when doing the first step (searching the level nodes), we retrieve all the elements that we
	 * need to read.
	 *
	 */
	protected void init() throws ComponentRuntimeException {
		InputStream isr = inputStream;

		// the data in the json file
		data = new ArrayList<List<String>>();

		List<Object> levelElements = new ArrayList<>();
		try {
			Configuration conf = Configuration.builder().options().build();
			DocumentContext dc = JsonPath.using(conf).parse(isr, fileEncoding);
			Object result = dc.read(queryTree.getLevel());
			if (result instanceof Map) {
				levelElements.add(result);
			} else if (result instanceof List<?>) {
				for (Object o : (List<?>) result) {
					levelElements.add(o);
				}
			} else {
				throw new Exception("No single values allowed.");
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Error reading json file on path " + queryTree.getLevel() + ": " + Errors.describe(e), e);
		}

		checkPaths(queryTree);
		data = getDataPerLevel(levelElements, queryTree);

		dataIterator = data.iterator();
		row = JsonQuery.getRowFromQuery(queryTree, aliasMap);
	}

	protected boolean fillRow(Row row) throws Exception {
		if (data != null && dataIterator.hasNext()) {
			count++;
			ArrayList<String> dataRow = (ArrayList<String>) dataIterator.next();
			if (dataRow != null) {
				try {
					for (int j = 0; j < dataRow.size(); j++) {
						row.getColumn(j).setValue(dataRow.get(j));
					}
					for (int j = dataRow.size(); j < row.size(); j++) { // no inner entry: not the values of the row before
						row.getColumn(j).setValue(null);
					}
				} catch (Exception e) {
					fail(log, "Error in export cell: " + count + " " + Errors.describe(e), Errors.internal(e));
				}
			}
			return true;
		} else { // finished ... do some cleanup
			return false;
		}
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected void cleanUp() {
		dataIterator = null;
		data = null;
		count = 0;
		try {
			inputStream.close();
		} catch (Exception e) {
			// closing is best effort
		}
	}

}
