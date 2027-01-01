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

package com.proclos.etl.components.function;

import java.util.HashMap;
import java.util.Map;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.components.config.function.LookupConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;

public class Lookup extends Function {

	private ISource source;
	private String defaultValue;
	private HashMap<String, Object> lookup;
	private String[] froms = null;
	private Views treeformat;
	private boolean isClone = false;
	private static final Logger log = LogManager.getLogger(Lookup.class);

	public Lookup() {
		setConfigurator(new LookupConfigurator());
	}

	public LookupConfigurator getConfigurator() {
		return (LookupConfigurator) super.getConfigurator();
	}

	private HashMap<String, Object> initLookup() throws ConfigurationException, ComponentRuntimeException {
		HashMap<String, Object> lookup = new HashMap<String, Object>();
		// get Source Processor
		IProcessor processor;
		if (source instanceof IView && ((IView) source).isTreeBased()) {
			processor = ((IView) source).getProcessor(treeformat);
		} else
			processor = source.getProcessor();
		if (processor != null) {
			getUsedProcessorList().add(processor);
			Map<String, String> map = getConfigurator().getMap();
			Row row = processor.next();
			if (row == null) {
				log.info("Lookup table in function " + getName() + " on source " + processor.getName() + " is empty.");
				return lookup;
			}
			String fromName = map.keySet().iterator().next();
			int[] keyCols = new int[froms.length];
			;
			int valueCol = 1;
			String toName = map.get(fromName);
			for (int i = 0; i < froms.length; i++) {
				IColumn key = row.getColumn(froms[i]);
				if (key == null) {
					throw new ConfigurationException("Column " + froms[i] + " not found in Lookup-source " + processor.getName());
				}
				keyCols[i] = row.indexOf(key);
			}

			IColumn valueColumn = row.getColumn(toName);
			if (valueColumn == null) {
				throw new ConfigurationException("Column " + toName + " not found in Lookup-source " + processor.getName());
			}
			if (defaultValue == null) {
				this.setValueType(valueColumn.getValueType());
			}
			valueCol = row.indexOf(valueColumn);

			while (row != null) {
				StringBuilder keyBuilder = new StringBuilder();

				keyBuilder.append(row.getColumn(keyCols[0]).getValueAsString());
				for (int i = 1; i < keyCols.length; i++) {
					keyBuilder.append(getConfigurator().getSeparator() + row.getColumn(keyCols[i]).getValueAsString());
				}
				Object value = row.getColumn(valueCol).getValue();
				lookup.put(keyBuilder.toString(), value);
				row = processor.next();
			}

		}
		return lookup;
	}

	protected Object transform(Row values) throws FunctionException {
		try {
			if (lookup == null)
				lookup = initLookup();
		} catch (Exception e) {
			// Avoid repeated calls of initLookup and Raise Error Message
			lookup = new HashMap<String, Object>();
			String message = "Error in Initialisation of Lookup function " + getName();
			if (e.getMessage() != null)
				message = message + ": " + e.getMessage();
			log.error(message);
			throw new FunctionException(message);
		}

		String key = null;
		StringBuilder keyBuilder = new StringBuilder();
		keyBuilder.append(values.getColumn(0).getValueAsString());
		for (int i = 1; i < froms.length; i++) {
			keyBuilder.append(getConfigurator().getSeparator() + values.getColumn(i).getValueAsString());
		}
		key = keyBuilder.toString();

		Object result = lookup.get(key);
		if (result == null)
			return defaultValue;
		else
			return result;
	}

	protected void validateInputs() throws ConfigurationException {
		checkInputSize(getConfigurator().getFromColumns().length, false);
	}

	protected void validateParameters() throws ConfigurationException {
		String sourceName = getConfigurator().getSourceName();
		if (sourceName == null) {
			throw new ConfigurationException("Parameter source must be specified.");
		}
	}

	public void close() {
		if (lookup != null) {
			if (!isClone)
				lookup.clear(); // only clear if not shared
			lookup = null;
		}
	}

	public synchronized void shareStaticResources(IFunction cloneFunction) throws ComponentRuntimeException {
		super.shareStaticResources(cloneFunction);
		if (cloneFunction instanceof Lookup) {
			try {
				if (lookup == null)
					lookup = initLookup();
				Lookup lookupClone = (Lookup) cloneFunction;
				lookupClone.lookup = lookup;
				lookupClone.isClone = true;
			} catch (ConfigurationException e) {
				throw new ComponentRuntimeException(e);
			}
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			defaultValue = getConfigurator().getDefault();
			if (defaultValue != null)
				defaultValue = defaultValue.replaceAll(NamingUtil.spaceValue(), " ");
			froms = getConfigurator().getFromColumns();
			treeformat = Views.valueOf(getConfigurator().getTreeFormat().toUpperCase());
			// add Source Manager
			source = getConfigurator().getSource();
			SourceManager manager = new SourceManager();
			addManager(manager);
			manager.add(source);
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	public boolean isSerial() {
		return false;
	}

}
