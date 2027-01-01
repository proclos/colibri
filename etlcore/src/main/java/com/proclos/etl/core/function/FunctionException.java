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

public class FunctionException extends Exception {

	private static final long serialVersionUID = -3635063585741654039L;
	private String column;
	private String value;

	public FunctionException() {
		super();
	}

	public FunctionException(String message) {
		super(message);
	}

	public FunctionException(String column, String value, String message) {
		super(message);
		this.column = column;
		this.value = value;
	}

	public FunctionException(Throwable throwable) {
		super(throwable.getMessage(), throwable);
	}

	public String getMessage(String functionName) {
		if (column != null) {
			return "Failed to transform value " + value + " of column " + column + " in function " + functionName + ": " + getMessage();
		}
		return "Failure in function " + functionName + ": " + getMessage();
	}

}
