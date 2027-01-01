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

import java.io.Serializable;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.rest.ApiException;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.undo.ObjectChange.Source;
import com.proclos.colibriweb.undo.UndoService.Entry;

import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/** The panel "Recent changes" in the page header: what the user changed in this scope, wherever, with Compare, Undo and Redo. */
@Named("recentChanges")
@ViewScoped
public class RecentChanges implements Serializable {

	private static final long serialVersionUID = 1L;
	private static final int SHOWN = 100;

	/** One line; {@code day} only at the first of a day. */
	public record Row(Long id, String day, String time, String type, String name, String place, String action, String mark, boolean undone, String problem)
			implements Serializable {
	}

	@Inject
	transient UndoService undoService;

	@Inject
	transient UserSession userSession;

	private Source filter;
	private List<Row> rows = new ArrayList<>();
	private Long compared;
	private transient List<Comparison> comparison;

	/** Reads the list; called when the panel opens. */
	public void load() {
		compared = null;
		comparison = null;
		rows = new ArrayList<>();
		LocalDate last = null;
		for (Entry e : undoService.list(userSession.getCurrentUser().getUsername(), userSession.getCurrentScope().getName(), filter, null, SHOWN)) {
			ObjectChange c = e.change();
			if (c.getItems().isEmpty()) {
				continue;
			}
			var at = c.getAt().atZone(ZoneId.systemDefault());
			ObjectChangeItem first = c.getItems().get(0);
			int more = c.getItems().size() - 1;
			rows.add(new Row(c.getId(), at.toLocalDate().equals(last) ? null : day(at.toLocalDate()), at.format(DateTimeFormatter.ofPattern("HH:mm")),
					first.getKind() == null ? first.getObjectType().getLabel() : first.getKind().substring(0, first.getKind().length() - 1),
					first.getName() + (more > 0 ? " and " + more + " more" : ""), first.getProjectName(), c.getAction().getWord(),
					c.getSource() == Source.MCP ? "AI" : c.getSource() == Source.REST ? "API" : null, c.isUndone(), e.problem()));
			last = at.toLocalDate();
		}
	}

	private static String day(LocalDate day) {
		LocalDate today = LocalDate.now();
		return day.equals(today) ? "Today" : day.equals(today.minusDays(1)) ? "Yesterday" : day.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
	}

	/** Opens the comparison of this change, or closes it. */
	public void compare(Long id) {
		compared = id.equals(compared) ? null : id;
		comparison = null;
	}

	public boolean isCompared(Long id) {
		return id.equals(compared);
	}

	public List<Comparison> getComparison() {
		if (comparison == null && compared != null) {
			try {
				comparison = undoService.compare(userSession.getCurrentUser().getUsername(), userSession.getCurrentScope().getName(), compared);
			} catch (ApiException e) {
				comparison = List.of(new Comparison(null, null, List.of(), null, e.getMessage()));
			}
		}
		return comparison;
	}

	/** The lines of a comparison's diff, with a style for what was removed and added. */
	public List<DiffLine> lines(Comparison c) {
		return c.xmlDiff() == null ? List.of() : c.xmlDiff().lines().map(l -> new DiffLine(l, l.startsWith("+") ? "added" : l.startsWith("-") ? "removed" : "")).toList();
	}

	public record DiffLine(String text, String style) {
	}

	public List<Row> getRows() {
		return rows;
	}

	public Source getFilter() {
		return filter;
	}

	public void setFilter(Source filter) {
		this.filter = filter;
	}

	public Source[] getSources() {
		return Source.values();
	}
}
