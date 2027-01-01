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

package com.proclos.etl.core.component;

/**
 * Exception class to be thrown in the {@link IComponent Component} initialization phase, when something unexpected and not recoverable has happened.
 * 
 * @author Christian Schwarzinger
 *
 */
public class InitializationException extends Exception {

	/**
	 * 
	 */
	private static final long serialVersionUID = 872334539002193444L;

	public InitializationException() {
		super();
	}

	public InitializationException(String message) {
		super(message);
	}

	/** Keeps the cause, so the stack of what failed reaches the log (error-handling-and-messages.md §3, rule 2). */
	public InitializationException(String message, Throwable cause) {
		super(message, cause);
	}

	public InitializationException(Throwable throwable) {
		super(throwable.getMessage(), throwable);
		// if (!(throwable instanceof ConfigurationException) && !(throwable instanceof CreationException) && !(throwable instanceof InitializationException))
		// initCause(throwable);
	}

}
