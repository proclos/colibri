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

package com.proclos.colibriweb.undo;

import java.util.HashMap;
import java.util.Map;

import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.undo.ObjectType.Ref;
import com.proclos.colibriweb.undo.UndoService.Entry;

import jakarta.enterprise.context.RequestScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/** The buttons "Undo last save" and "Redo" beside Save in the editors. */
@Named("editorUndo")
@RequestScoped
public class EditorUndo {

	@Inject
	UndoService undoService;

	@Inject
	UndoBar undoBar;

	@Inject
	UserSession userSession;

	/** What the buttons of one object show. Not a record: EL reads only the components of one. */
	public static final class State {

		private final Entry undo, redo;

		State(Entry undo, Entry redo) {
			this.undo = undo;
			this.redo = redo;
		}

		public Long getUndoId() {
			return undo == null ? null : undo.change().getId();
		}

		public Long getRedoId() {
			return redo == null ? null : redo.change().getId();
		}

		public boolean isUndoable() {
			return undo != null && undo.problem() == null;
		}

		public boolean isRedoable() {
			return redo != null && redo.problem() == null;
		}

		public String getUndoTitle() {
			if (undo == null) {
				return "Nothing to undo: no save of yours is kept";
			}
			return "Undo " + words(undo) + (undo.problem() == null ? "" : ": not possible, " + undo.problem());
		}

		public String getRedoTitle() {
			return redo == null ? "" : "Repeat " + words(redo);
		}

		/** The question when the editor has unsaved changes. */
		public String getUndoQuestion() {
			return undo == null ? "" : "Undo " + words(undo) + "? Your unsaved changes are lost.";
		}

		private static String words(Entry e) {
			return "your " + switch (e.change().getAction()) {
			case CREATED -> "creation";
			case DELETED -> "delete";
			default -> "save";
			} + " of " + UndoBar.time(e.change().getAt());
		}
	}

	/** Read once per phase: the state before an action is not the one after it. */
	private final Map<String, State> states = new HashMap<>();

	public State of(Object instance) {
		Ref ref = ObjectType.of(instance);
		if (ref == null || !undoBar.isAvailable()) {
			return new State(null, null);
		}
		return states.computeIfAbsent(FacesContext.getCurrentInstance().getCurrentPhaseId() + " " + ref, k -> {
			String user = userSession.getCurrentUser().getUsername(), scope = userSession.getCurrentScope().getName();
			return new State(undoService.last(user, scope, ref), undoService.redoable(user, scope, ref));
		});
	}
}
