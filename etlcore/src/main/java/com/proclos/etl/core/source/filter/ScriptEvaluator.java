/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.core.source.filter;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.scriptapi.ScriptExecutor;
import com.proclos.etl.core.util.TypeConversionUtil;

import org.apache.logging.log4j.LogManager;

public class ScriptEvaluator implements IEvaluator {

	private ScriptExecutor executor;
	private static final Logger log = LogManager.getLogger(ScriptEvaluator.class);

	public ScriptEvaluator(IContext context, String script, String engineName) throws ConfigurationException {
		executor = new ScriptExecutor(context, script, engineName);
	}

	public boolean evaluate(Object expression) throws ComponentRuntimeException {
		int count = 1;
		if (expression instanceof Row) {
			Row row = (Row) expression;
			for (IColumn column : row.getColumns()) {
				Object columnconvert;
				try {
					columnconvert = TypeConversionUtil.convert(column);
				} catch (Exception e) {
					columnconvert = column;
					log.debug("Conversion problem in script: " + e.getMessage());
				}
				executor.getBindings().put(column.getName(), columnconvert);
				// Generic aliases for inputs in Script: _input1, _input2,...
				executor.getBindings().put("_input" + Integer.toString(count), columnconvert);
				count = count + 1;
			}
		} else {
			executor.getBindings().put("VALUE", expression);
		}
		Object result = null;
		result = executor.execute();
		if (result instanceof Boolean) {
			return ((Boolean) result).booleanValue();
		}
		if (result instanceof String) {
			return ((String) result).equals("1");
		}
		if (result instanceof Number) {
			return ((Number) result).doubleValue() == 1;
		}
		return result != null;
	}

	@Override
	public boolean isIgnoreCase() {
		return false;
	}

}
