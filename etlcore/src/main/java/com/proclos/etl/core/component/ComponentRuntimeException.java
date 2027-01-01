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

package com.proclos.etl.core.component;

/**
 * Exception class to be thrown in the {@link IComponent Component} runtime phase, when something unexpected and not recoverable has happened.
 * 
 * @author Christian Schwarzinger
 *
 */
public class ComponentRuntimeException extends Exception {

	/**
	 * 
	 */
	private static final long serialVersionUID = -1172715114665364053L;

	public ComponentRuntimeException() {
		super();
	}

	public ComponentRuntimeException(String message) {
		super(message);
	}

	public ComponentRuntimeException(String message, Throwable throwable) {
		super(message, throwable);
	}

	public ComponentRuntimeException(Throwable throwable) {
		super(throwable.getMessage(), throwable);
	}

}
