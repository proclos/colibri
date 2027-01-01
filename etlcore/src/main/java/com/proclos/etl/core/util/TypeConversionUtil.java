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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Types;

import org.apache.commons.lang3.math.NumberUtils;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class TypeConversionUtil {

	private TypeConversionUtil() {
	}

	private static Double getDouble(Object value, Double maxvalue) throws ComponentRuntimeException {
		Double d = convertToNumeric(value.toString());
		if (Math.abs(d) > maxvalue)
			throw new ComponentRuntimeException("Number exceeds maximal value");
		return d;
	}

	/** Not by way of a double, which has only 15 to 17 digits: longer numbers (order or barcode numbers) would change. */
	private static long getLong(Object value) throws ComponentRuntimeException {
		double d = getDouble(value, (double) Long.MAX_VALUE);
		BigDecimal number;
		try {
			number = new BigDecimal(convertToNumericString(value.toString()));
		} catch (NumberFormatException e) { // what only Double reads, as NaN
			return (long) d;
		}
		return checkLong(number);
	}

	/** Without its decimals; a number that doesn't fit is an error, see {@link #checkRange}. */
	private static long checkLong(Number number) throws ComponentRuntimeException {
		BigInteger whole;
		if (number instanceof BigDecimal d) {
			long digits = (long) d.precision() - d.scale(); // before the point; not written out where they are far too many or none
			whole = digits > 20 ? null : digits <= 0 ? BigInteger.ZERO : d.toBigInteger();
		} else if (number instanceof BigInteger i) {
			whole = i;
		} else if (number instanceof Double || number instanceof Float) {
			double d = number.doubleValue();
			if (d >= 0x1p63 || d < -0x1p63)
				throw new ComponentRuntimeException("Number exceeds maximal value");
			return number.longValue();
		} else {
			return number.longValue();
		}
		if (whole == null || whole.bitLength() > 63)
			throw new ComponentRuntimeException("Number exceeds maximal value");
		return whole.longValue();
	}

	/** A number that doesn't fit is an error: narrowed, it would silently become another one. */
	private static Number checkRange(Number number, int max) throws ComponentRuntimeException {
		double d = number.doubleValue();
		if (d > max || d < -max - 1.0)
			throw new ComponentRuntimeException("Number exceeds maximal value");
		return number;
	}

	/**
	 * converts the value of the input column to an object of the type defined by {@link IColumn#getValueType()}
	 * 
	 * @param column
	 *            the input column
	 * @return an object of the type defined by {@link IColumn#getValueType()}
	 * @throws FunctionException
	 */
	public static Object convert(IColumn column) throws ComponentRuntimeException {
		Class<?> clazz = column.getValueType();
		if (column.getValue() == null)
			return column.getValue();
		Object value;
		if (clazz.equals(String.class))
			value = column.getValueAsString();
		else
			value = column.getValue();
		try {
			if (value == null)
				return null;
			if (clazz.isInstance(value)) // value is of type class or can be cast directly. Everything is fine.
				return clazz.cast(value);
			if (clazz.equals(String.class))
				return value.toString();
			// An OLAP element converts to its numeric id for any Number target type and to its name otherwise. This is how the cube load's
			// drillthrough "id mode" works (see CubeProcessorBuilder): the target type set on the DimensionNode selects id or name.
			// Note the id is narrowed like any other number below -- Integer.class for element ids.
			if (IElement.class.isAssignableFrom(value.getClass())) { // we have an element to convert
				IElement element = (IElement) value;
				if (Number.class.isAssignableFrom(clazz)) {
					value = element.getId();
				} else {
					value = element.getName();
				}
			}
			if (Number.class.isAssignableFrom(value.getClass())) { // we need a number and already have a number - better performance
				Number number = (Number) value;
				if (clazz.equals(Double.class))
					return Double.valueOf(number.doubleValue()); // recognize numbers like 55,3 as a double
				if (clazz.equals(Integer.class))
					return Integer.valueOf(checkRange(number, Integer.MAX_VALUE).intValue());
				if (clazz.equals(Long.class))
					return Long.valueOf(checkLong(number));
				if (clazz.equals(Byte.class))
					return Byte.valueOf(checkRange(number, Byte.MAX_VALUE).byteValue());
				if (clazz.equals(Float.class))
					return Float.valueOf(number.floatValue());
				if (clazz.equals(Short.class))
					return Short.valueOf(checkRange(number, Short.MAX_VALUE).shortValue());
			}
			// convert via string intermediate
			if (clazz.equals(Double.class))
				return convertToNumeric(value.toString()); // recognize numbers like 55,3 as a double
			if (clazz.equals(Integer.class))
				return Integer.valueOf(getDouble(value, (double) Integer.MAX_VALUE).intValue());
			if (clazz.equals(Long.class))
				return Long.valueOf(getLong(value));
			if (clazz.equals(Byte.class))
				return Byte.valueOf(getDouble(value, (double) Byte.MAX_VALUE).byteValue());
			if (clazz.equals(Float.class))
				return Float.valueOf(getDouble(value, (double) Float.MAX_VALUE).floatValue());
			if (clazz.equals(Short.class))
				return Short.valueOf(getDouble(value, (double) Short.MAX_VALUE).shortValue());
			if (clazz.equals(BigInteger.class))
				return new BigInteger(value.toString());
			if (clazz.equals(BigDecimal.class))
				return new BigDecimal(value.toString());
			if (clazz.equals(Boolean.class))
				return Boolean.parseBoolean(value.toString());
			// add primitive types
			if (clazz.equals(double.class))
				return (double) convertToNumeric(value.toString()); // recognize numbers like 55,3 as a double
			if (clazz.equals(int.class))
				return (int) (getDouble(value, (double) Integer.MAX_VALUE).intValue());
			if (clazz.equals(long.class))
				return getLong(value);
			if (clazz.equals(short.class))
				return (short) (getDouble(value, (double) Short.MAX_VALUE).longValue());
			if (clazz.equals(byte.class))
				return (byte) (getDouble(value, (double) Byte.MAX_VALUE).byteValue());
			if (clazz.equals(boolean.class))
				return value.toString().equalsIgnoreCase(Boolean.TRUE.toString());
			return value;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to convert value " + value + " in column " + column.getName() + " to type " + column.getValueType(), e);
		}
	}

	/**
	 * fast test if a given input data is numeric or not
	 * 
	 * @param inputData
	 *            the data to be tested for being numeric
	 * @return true, if numeric, false otherwise.
	 */
	public static boolean isNumeric(String inputData) {
		return NumberUtils.isCreatable(inputData);
	}

	public static Double convertToNumeric(String inputData) throws NumberFormatException {
		return Double.valueOf(convertToNumericString(inputData));
	}

	public static Double convertToNumeric(String inputData, Double defaultValue) {
		String numericString = convertToNumericString(inputData);
		try {
			return Double.valueOf(numericString);
		} catch (NumberFormatException e) {
			return defaultValue;
		}
	}

	/**
	 * converts input data to a numerical format with "." as decimal separator and without grouping separator e.g. 1.234,56 to 1234.56 Default value is "0" for initial inputs.
	 * A single comma is the decimal separator: the data doesn't say in which language its numbers are written. With a point after it, as in 1,234.56, it can't be
	 * one: such a text is returned as it is, and is no number.
	 * 
	 * @param inputData
	 *            the data to be converted
	 * @return the converted string
	 */
	public static String convertToNumericString(String inputData) {
		String numericValue = inputData;
		if (inputData == null || inputData.isEmpty())
			numericValue = "0";
		else if (inputData.equalsIgnoreCase(Boolean.TRUE.toString()))
			numericValue = "1";
		else if (inputData.equalsIgnoreCase(Boolean.FALSE.toString()))
			numericValue = "0";
		else if (inputData.contains(",") && inputData.indexOf(',') != inputData.length() - 1 && inputData.indexOf(',') == inputData.lastIndexOf(',')
				&& inputData.lastIndexOf('.') < inputData.indexOf(',')) {
			// replace the group separator
			// replace the comma with dot so that java will recognize the string as double
			numericValue = inputData.replaceAll("\\.", "").replace(",", ".");
		}
		return numericValue;
	}

	public static Object convertAttribute(IAttribute attribute, IElement e) throws NumberFormatException {
		Object value = e.getAttributeValue(attribute);
		if (attribute.getType().equals(ElementType.ELEMENT_NUMERIC)) {
			return convertToNumeric(value != null ? value.toString() : null);
		} else {
			return value;
		}
	}

	/**
	 * map the sqlType to Java Type based on http://docs.oracle.com/javase/6/docs/technotes/guides/jdbc/getstart/mapping.html#table1
	 * 
	 * @param type
	 *            sqltype as in java.sqlTypes
	 * @return
	 */
	public static Class<?> convertSqlTypetoJavaClass(int type) {
		Class<?> result = Object.class;

		switch (type) {
			case Types.CHAR:
			case Types.VARCHAR:
			case Types.LONGVARCHAR:
				result = String.class;
				break;

			case Types.NUMERIC:
			case Types.DECIMAL:
				result = BigDecimal.class;
				break;

			case Types.BIT:
				result = Boolean.class;
				break;

			case Types.TINYINT:
			case Types.SMALLINT:
			case Types.INTEGER:
				// to avoid out of range exception, happened in sqlite

			case Types.BIGINT:
				result = Long.class;
				break;

			case Types.REAL:
				result = Float.class;
				break;

			case Types.FLOAT:
			case Types.DOUBLE:
				result = Double.class;
				break;

			case Types.BINARY:
			case Types.VARBINARY:
			case Types.LONGVARBINARY:
				result = Byte[].class;
				break;

			case Types.DATE:
				result = java.sql.Date.class;
				break;

			case Types.TIME:
				result = java.sql.Time.class;
				break;

			case Types.TIMESTAMP:
				result = java.sql.Timestamp.class;
				break;
		}

		return result;
	}
}
