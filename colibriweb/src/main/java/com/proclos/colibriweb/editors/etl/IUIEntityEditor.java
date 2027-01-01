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

package com.proclos.colibriweb.editors.etl;

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.addGlobalInfo;
import static org.omnifaces.util.Messages.addGlobalWarn;

import com.proclos.colibriweb.util.UiNames;
import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.LogManager;


public interface IUIEntityEditor<T> {

	public T getEntity();

	public T getPersistedEntity();

	public void applyChanges();

	public void saveChanges();

	public void revertChanges();

	public default void raiseInfoMessage(int actionCode) {
		switch (actionCode) {
			case 0: {
				info(UiNames.entity(getEntity().getClass()) + " applied");
				break;
			}
			case 1: {
				info(UiNames.entity(getEntity().getClass()) + " saved");
				break;
			}
			case 2: {
				info(UiNames.entity(getEntity().getClass()) + " reverted");
				break;
			}
			default:
				break;
		}
	}

	// ---------------------------------------------------------------
	// UI messages
	// ---------------------------------------------------------------
	public default void error(String message) {
		addGlobalError(message);
		LogManager.getLogger(getClass()).error(message);
	}

	/**
	 * A failure of an action: the user sees "{@code what}: description" ({@link Errors#describe}: the message of an expected
	 * failure, "internal error …, details in the server log" for a bug); the log gets the stack trace for a bug, one WARN
	 * line otherwise.
	 */
	public default void error(String what, Throwable e) {
		addGlobalError(what + ": " + Errors.describe(e));
		if (Errors.isInternal(e)) {
			LogManager.getLogger(getClass()).error(what + ": " + e, e);
		} else {
			LogManager.getLogger(getClass()).warn(what + ": " + Errors.describe(e));
		}
	}

	/** A mistake in what the user entered: shown as an error, but nothing failed, so the log only notes it (INFO). */
	public default void inputError(String message) {
		addGlobalError(message);
		LogManager.getLogger(getClass()).info("Refused input: " + message);
	}

	public default void warn(String message) {
		addGlobalWarn(message);
		LogManager.getLogger(getClass()).warn(message);
	}

	public default void info(String message) {
		addGlobalInfo(message);
		LogManager.getLogger(getClass()).info(message);
	}

}
