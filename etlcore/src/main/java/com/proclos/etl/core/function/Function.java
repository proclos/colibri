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

package com.proclos.etl.core.function;

import com.proclos.etl.core.util.Errors;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.AliasMapElement;
import com.proclos.etl.core.aliases.IAliasElement;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.function.FunctionConfigurator;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.TypeConversionUtil;

/**
 * Abstract base class for {@link IFunction Functions}. All concrete function implementations should inherit from this class. This class fusions the functionality of the
 * {@link com.proclos.etl.core.component.IComponent} Interface and the {@link IFunction} Interface, so that functions can act both as components and {@link IColumn Columns}. <br>
 * Methods intended to be overloaded by subclasses:
 * <ul>
 * <li>{@link #transform(Row)}: mandatory - does to i/o transformation</li>
 * <li>{@link #validateInputs()}: optional - does input validation</li>
 * <li>{@link #validateParameters()}: optional - does parameter validation</li>
 * </ul>
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Function extends Component implements IFunction {

	/**
	 * Enumeration of allowed input / output types mapping to java classes.
	 * 
	 * @author chris
	 *
	 */
	protected static enum Types {
		tDouble, tInteger, tLong, tByte, tFloat, tShort, tString, tObject, tint, tdouble, tbyte, tfloat, tshort, tlong, tDate, tTimestamp, tboolean, tBoolean
	}

	private static final Logger log = LogManager.getLogger(Function.class);

	private Row inputs = new Row();
	private Row calculatedInputs;
	private HashMap<String, Object> lookup = new HashMap<String, Object>(100);
	private LinkedList<String> fifo = new LinkedList<String>();
	private int cacheSize = 100;
	private Column output;
	private IColumn rowCountColumn;
	private int counter = 0;
	private boolean isForceEval = false;
	private List<IProcessor> processors = new ArrayList<IProcessor>();
	private int currentRowCount = -1;
	private Object currentValue;

	public Function() {
		setConfigurator(new FunctionConfigurator());
	}

	public FunctionConfigurator getConfigurator() {
		return (FunctionConfigurator) super.getConfigurator();
	}

	protected String toString(Object[] objects) {
		StringBuffer buffer = new StringBuffer();
		for (Object o : objects) {
			if (o != null)
				buffer.append(o.toString() + " ");
			else
				buffer.append("NULL ");
		}
		return buffer.toString();
	}

	/**
	 * gets the java classes for types defined by {@link Types}
	 * 
	 * @param inputTypes the types as string
	 * @return the java classes corresponding to these types.
	 */
	protected Class<?>[] getClassesForTypes(String[] inputTypes) {
		Class<?>[] classes = new Class[inputTypes.length];
		for (int i = 0; i < inputTypes.length; i++) {
			if (inputTypes[i] == null) {
				classes[i] = String.class;
			} else {
				Types t = Types.valueOf("t" + inputTypes[i]);
				switch (t) { // first test for primitives then for classes.
				case tint:
					classes[i] = Integer.TYPE;
					break;
				case tdouble:
					classes[i] = Double.TYPE;
					break;
				case tshort:
					classes[i] = Short.TYPE;
					break;
				case tlong:
					classes[i] = Long.TYPE;
					break;
				case tbyte:
					classes[i] = Byte.TYPE;
					break;
				case tfloat:
					classes[i] = Float.TYPE;
					break;
				case tboolean:
					classes[i] = Boolean.TYPE;
					break;
				case tString:
					classes[i] = String.class;
					break;
				case tDouble:
					classes[i] = Double.class;
					break;
				case tInteger:
					classes[i] = Integer.class;
					break;
				case tLong:
					classes[i] = Long.class;
					break;
				case tByte:
					classes[i] = Byte.class;
					break;
				case tFloat:
					classes[i] = Float.class;
					break;
				case tShort:
					classes[i] = Short.class;
					break;
				case tDate:
					classes[i] = Date.class;
					break;
				case tTimestamp:
					classes[i] = Timestamp.class;
					break;
				case tBoolean:
					classes[i] = Boolean.class;
					break;
				case tObject:
					classes[i] = Object.class;
					break;
				default:
					classes[i] = String.class;
					break;
				}
			}
		}
		return classes;
	}

	/**
	 * gets the canonical java class name for a type defined by {@link Types}
	 * 
	 * @param inputType the type as string
	 * @return the class name
	 * @throws ConfigurationException
	 */
	protected Class<?> getClassnameForType(String inputType) throws ConfigurationException {
		Types t = Types.valueOf("t" + inputType);
		switch (t) { // first test for primitives then for classes.
		case tint:
			return Integer.class;
		case tInteger:
			return Integer.class;
		case tdouble:
			return Double.class;
		case tDouble:
			return Double.class;
		case tshort:
			return Short.class;
		case tShort:
			return Short.class;
		case tlong:
			return Long.class;
		case tboolean:
			return Boolean.class;
		case tBoolean:
			return Boolean.class;
		case tLong:
			return Long.class;
		case tbyte:
			return Byte.class;
		case tByte:
			return Byte.class;
		case tString:
			return String.class;
		case tfloat:
			return Float.class;
		case tFloat:
			return Float.class;
		case tObject:
			return Object.class;
		case tDate:
			return Date.class;
		case tTimestamp:
			return Timestamp.class;
		default:
			throw new ConfigurationException("Input type must be one of the following:" + toString(Types.values()));
		}
	}

	/**
	 * gets the java canonical java class names for some types defined by {@link Types}
	 * 
	 * @param inputTypes the types as String
	 * @return the classnames for these types.
	 * @throws ConfigurationException
	 */
	protected Class<?>[] getClassnamesForTypes(String[] inputTypes) throws ConfigurationException {
		Class<?>[] names = new Class<?>[inputTypes.length];
		for (int i = 0; i < inputTypes.length; i++) {
			if (inputTypes[i] == null) {
				names[i] = null;
			} else {
				names[i] = getClassnameForType(inputTypes[i]);
			}
		}
		return names;
	}

	/**
	 * converts the value of the input column to an object of the type defined by {@link IColumn#getValueType()}
	 * 
	 * @param column the input column
	 * @return an object of the type defined by {@link IColumn#getValueType()}
	 * @throws FunctionException
	 */
	protected Object convert(IColumn column) throws FunctionException {
		try {
			return TypeConversionUtil.convert(column);
		} catch (Exception e) {
			throw new FunctionException(column.getName(), column.getValueAsString(), e.getMessage());
		}
	}

	/**
	 * Method for for input/output transformation to be implemented by subclasses
	 * 
	 * @param values the array of values from the input nodes of this transformation
	 * @return the transformed output value
	 */
	protected Object transform(Row inputs) throws FunctionException {
		Object[] values = new Object[inputs.size()];
		for (int i = 0; i < inputs.size(); i++) {
			IColumn c = inputs.getColumn(i);
			values[i] = c.getValue();
		}
		return transform(values);
	}

	/**
	 * Method for for input/output transformation for backwards compatibility. Use {@link #transform(Row)} instead.
	 * 
	 * @param values the values of the inputs for this transformation
	 * @return the result of the transformer.
	 * @depreciated
	 */
	protected Object transform(Object[] values) {
		return null;
	}

	/**
	 * sets the size of the cache of input/output mappings this functions has. If a mapping is in cache {@link #transform(Row)} is NOT called but the mapped value is returned gaining
	 * performance especially for scripting functions
	 * 
	 * @param cacheSize the number of input/output mappings to cache.
	 */
	protected void setCacheSize(int cacheSize) {
		this.cacheSize = cacheSize;
	}

	protected int getCacheSize() {
		return cacheSize;
	}

	public boolean isCached() {
		return cacheSize > 0;
	}

	/**
	 * gets the hash key of the current input row values for cache lookup.
	 * 
	 * @param row the input row
	 * @return the hash key
	 */
	protected String getKey(Row row) {
		StringBuffer buf = new StringBuffer();
		for (IColumn c : row.getColumns()) {
			if (c.getValue() == null) {
				buf.append("-;");
			} else { // with its length: "a@b","c" and "a","b@c" are different inputs
				String value = c.getValueAsString();
				buf.append(value.length()).append(':').append(value);
			}
		}
		return buf.toString();
	}

	public void setValue(Object value) {
		// do nothing value is calculated
	}

	public int getCalculationCount() {
		return counter;
	}

	protected Row getCalculatedInputs(Row inputs) {
		if (calculatedInputs == null || calculatedInputs.size() != inputs.size()) { // init calculated row
			calculatedInputs = new Row();
			for (IColumn c : inputs.getColumns()) {
				Column cc = ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c);
				cc.mimic(c);
				calculatedInputs.addColumn(cc);
			}
		}
		for (int i = 0; i < inputs.size(); i++) {// fill calculated row
			calculatedInputs.getColumn(i).setValue(inputs.getColumn(i).getValue());
		}
		return calculatedInputs;
	}

	/**
	 * gets the output value of the function
	 */
	public synchronized final Object getValue() {
		try {
			if (currentRowCount == getRowCount()) {
				return currentValue;
			}
			currentValue = null; // else a failure would leave the value of the row before
			isForceEval = true; // function is requested to be evaluated. we expect, that this will happen again force evaluation in the corresponding Transforminputprocessor to get correct time measurements.
			Row calculated = getCalculatedInputs(getInputs()); // precalculate inputs outside of own processing time
			Object value = null;
			String key = isCached() ? getKey(calculated) : null; // built once: it is a string of all input values
			boolean known = false;
			if (key != null) {
				value = lookup.get(key);
				known = value != null || lookup.containsKey(key); // an empty result is one, too
			}
			if (!known) {
				value = transform(calculated);
				counter++;
				if (key != null) {
					if (fifo.size() >= getCacheSize()) {
						String removeKey = fifo.removeLast();
						lookup.remove(removeKey);
					}
					fifo.addFirst(key);
					lookup.put(key, value);
				}
			}
			currentValue = value;
			return value;
		} catch (FunctionException e) {
			currentValue = null;
			getLog().warn(e.getMessage(getName()));
		} finally {
			currentRowCount = getRowCount();
		}
		/*
		 * catch (Exception e) { getLog().warn("Unexpected exception caught in Function "+getName()+": "+e.getClass().getCanonicalName()+" - "+e.getMessage()); }
		 */
		return null;
	}

	/**
	 * adds a column to the input
	 * 
	 * @param input the input column
	 */
	protected void addInput(IColumn input) {
		if (input != null) {
			inputs.addColumn(input);
		}
	}

	public Row getInputs() {
		return inputs;
	}

	public void setRowCountColumn(IColumn rowCountColumn) {
		this.rowCountColumn = rowCountColumn;
	}

	public int getRowCount() {
		try {
			return (Integer) rowCountColumn.getValue();
		} catch (Exception e) {
			throw new RuntimeException("RowCountColumn not set or not valid in function " + getName());
		}
	}

	/**
	 * checks for a certain number of inputs.
	 * 
	 * @param number    the number of inputs to have
	 * @param allowMore allow also more than specified by number
	 * @throws ConfigurationException
	 */
	protected void checkInputSize(int number, boolean allowMore) throws ConfigurationException {
		boolean result;
		if (allowMore)
			result = (getInputs().size() >= number);
		else
			result = (getInputs().size() == number);
		if (!result) {
			throw new ConfigurationException("Wrong number of inputs. Expected: " + number + " - Encountered: " + getInputs().size());
		}
	}

	// Override this to do ParameterValidation
	protected void validateParameters() throws ConfigurationException {
		// to be overridden by specific transformers
	}

	// Override this to do InputValidation
	protected void validateInputs() throws ConfigurationException {
		// to be overridden by specific transformers
	}

	protected Logger getLog() {
		return log;
	}

	public Class<?> getValueType() {
		return output.getValueType();
	}

	public void setValueType(Class<?> type) {
		output.setValueType(type);
	}

	@Override
	public void setAliasElement(IAliasElement aliasElement) {
		output.setAliasElement(aliasElement);
	}

	@Override
	public IAliasElement getAliasElement() {
		return output.getAliasElement();
	}

	public boolean isEmpty() {
		// own value is always null, since we do not allow constant transformers
		return true;
	}

	public String getValueAsString() {
		output.setValue(getValue());
		return output.getValueAsString();
	}

	public void mimic(IColumn source) {
		output.mimic(source);
	}

	protected IColumn getOutputColumn() {
		return output;
	}

	public void test() throws ComponentRuntimeException {
		// To be overloaded by subclasses!
	}

	public void close() {
		processors.clear();
		// To be overloaded by subclasses!
	}

	public List<IProcessor> getUsedProcessorList() {
		return processors;
	}

	public boolean isForceEval() {
		return isForceEval;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			if (getParameter("buffered", "true").equalsIgnoreCase("false")) {
				setCacheSize(0); // deactivate caching
			}
			isForceEval = getParameter("forceEval", "false").equalsIgnoreCase("true") || getParameter("#forceEval", "false").equalsIgnoreCase("true");
			output = new Column(getName());
			String[] inputNames = getConfigurator().getInputNames();
			String[] inputTypes = getConfigurator().getInputTypes();
			String[] inputValues = getConfigurator().getInputValues();
			String[] aliases = getConfigurator().getAliases();
			AliasMap map = new AliasMap();
			Class<?>[] inputClassNames = getClassnamesForTypes(inputTypes);
			for (int j = 0; j < inputNames.length; j++) {
				String inputName = inputNames[j];
				String inputValue = inputValues[j];
				Class<?> inputClassName = inputClassNames[j];
				CoordinateNode column = ColumnNodeFactory.getInstance().createCoordinateNode(inputName, new Column(inputName));
				column.setValueType(inputClassName);
				if (inputValue != null) { // a constant
					column.setName(inputValue + "ETL_CONST_FIELD" + j); // otherwise, constant inputs will always have the same name
					column.setValue(inputValue);
				}
				addInput(column);
				String alias = aliases[j];
				if (alias != null) {
					AliasMapElement me = new AliasMapElement(alias, j + 1);
					map.map(me);
				}
			}
			setValueType(getClassnameForType(getParameter("type", "String")));
			getInputs().setAliases(map);
			validateParameters();
			validateInputs();
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}
