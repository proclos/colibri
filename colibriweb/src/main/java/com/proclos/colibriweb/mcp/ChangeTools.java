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

package com.proclos.colibriweb.mcp;

import java.time.temporal.ChronoUnit;
import java.util.List;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.undo.ObjectChange;
import com.proclos.colibriweb.undo.ObjectChange.Source;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.undo.UndoService;

import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * The part of both MCP servers in the undo of changes ({@link UndoService}): the change id a save's answer names, the list of
 * changes, and taking back or repeating one. Without a change id only what the user changed through an AI client is taken
 * back, never what they did by hand (decided 2026-12-24, plan undo-core.md Q4).
 */
@ApplicationScoped
class ChangeTools {

	@Inject
	UndoService undo;

	/** What a save's answer says on undo; the tool's change is recorded by it, as made through an AI client. */
	static String hint(String tool) {
		Long id = UndoRecorder.aiClientChange();
		String problem = UndoRecorder.problem();
		if (problem != null) {
			return " This change can't be taken back: " + problem + ".";
		}
		return id == null ? " (Nothing differs from before: no change to take back.)" : " Change id " + id + ": " + tool + " with change " + id + " takes it back.";
	}

	/** Takes back the change with this id, or without one {@code last}, the user's last change of the object through an AI client. */
	String undo(ColibriUser user, String scope, Long changeId, ObjectChange last, String object) {
		if (changeId == null && last == null) {
			throw new ToolCallException("You have no change of " + object + " through an AI client to take back (" + undo.keptWords()
					+ "); list_changes shows your changes, also those made elsewhere, which undo takes by their change id.");
		}
		return ToolSupport.call(() -> undo.undo(user, scope, changeId != null ? changeId : last.getId(), Source.MCP)).report();
	}

	String redo(ColibriUser user, String scope, Long changeId) {
		if (changeId == null) {
			throw new ToolCallException("Give change: the id of the change you took back (list_changes shows it).");
		}
		return ToolSupport.call(() -> undo.redo(user, scope, changeId, Source.MCP)).report();
	}

	/** The user's changes, a line each. */
	String list(ColibriUser user, String scope, Integer limit) {
		List<UndoService.Entry> entries = undo.list(user.getUsername(), scope, null, null, limit == null || limit <= 0 ? 20 : Math.min(limit, 200));
		if (entries.isEmpty()) {
			return "You have no changes here (" + undo.keptWords() + ").";
		}
		StringBuilder out = new StringBuilder("Your changes, newest first (").append(undo.keptWords()).append("):");
		for (UndoService.Entry e : entries) {
			ObjectChange c = e.change();
			out.append("\n- change ").append(c.getId()).append(", ").append(c.getAt().truncatedTo(ChronoUnit.SECONDS)).append(": ").append(e.title()).append(' ')
					.append(c.getAction().getWord()).append(switch (c.getSource()) {
					case MCP -> " through an AI client";
					case REST -> " through the REST API";
					case WEB -> " in the web interface";
					});
			if (c.isUndone()) {
				out.append(", taken back").append(e.problem() == null ? " (redo_change repeats it)" : "");
			} else if (e.problem() != null) {
				out.append(", can't go back now: ").append(e.problem());
			}
		}
		return out.toString();
	}
}
