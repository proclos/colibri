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

package com.proclos.colibriweb.tags;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.primefaces.event.SelectEvent;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import com.proclos.colibriweb.system.Security;

/**
 * Changing an object's tags needs the manage permission of the current scope, in ETL and KJUB; the templates show
 * the input read-only otherwise.
 * <p>
 * The tag input of one object (tagsInput.xhtml): its tags as chips, and a field that offers the tags of the list
 * which the object does not carry yet. For an object with one tag at most, the field is there only while it has none. Someone with the manage permission can also enter a new word, which
 * joins the list. A tag that is on the object but no longer in the list can be removed, not added.
 */
public class TagSelection {

	/** shown in the suggestions behind a word that is not a tag yet */
	private static final String NEW_SUFFIX = " (new tag)";

	private final Supplier<ITaggable> object;
	private final Runnable changed;
	private String input;

	/**
	 * @param object  the object being edited, asked for with every use: editors swap their working copy
	 * @param changed called after the tags changed, to mark the editor as unsaved; may be null
	 */
	public TagSelection(Supplier<ITaggable> object, Runnable changed) {
		this.object = object;
		this.changed = changed;
	}

	public List<String> getAssigned() {
		ITaggable o = object.get();
		return o == null ? new ArrayList<>() : Tags.parse(o.getTags());
	}

	public boolean isOffered(String tag) {
		return Tags.contains(TagService.instance().offered(), tag);
	}

	public boolean isCanCreate() {
		return Security.instance().hasManagePermission();
	}

	/** The suggestions for what is typed: the list's tags that are not assigned, and for a manager the typed word itself if it is new. */
	public List<String> complete(String query) {
		String q = query == null ? "" : query.trim();
		List<String> assigned = getAssigned();
		List<String> offered = TagService.instance().offered();
		List<String> result = new ArrayList<>();
		for (String tag : offered) {
			if (!Tags.contains(assigned, tag) && tag.toLowerCase().contains(q.toLowerCase())) {
				result.add(tag);
			}
		}
		if (!q.isEmpty() && isCanCreate() && !Tags.contains(offered, q) && !Tags.contains(assigned, q) && Tags.invalid(q) == null) {
			result.add(q + NEW_SUFFIX);
		}
		return result;
	}

	public void onSelect(SelectEvent<String> event) {
		add(event.getObject());
		input = null;
	}

	public void add(String choice) {
		if (choice == null || choice.isBlank()) {
			return;
		}
		String tag = choice.endsWith(NEW_SUFFIX) ? choice.substring(0, choice.length() - NEW_SUFFIX.length()) : choice;
		if (!isOffered(tag)) {
			try {
				tag = TagService.instance().create(tag);
			} catch (RuntimeException e) {
				FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, e.getMessage(), e.getMessage()));
				return;
			}
		}
		List<String> assigned = getAssigned();
		if (isSingle()) { // the input offers the field only while there is no tag; never more than one
			store(new ArrayList<>(List.of(tag)));
		} else if (!Tags.contains(assigned, tag)) {
			assigned.add(tag);
			store(assigned);
		}
	}

	/** Whether the object carries one tag at most: the field to choose one is shown only while it has none. */
	public boolean isSingle() {
		ITaggable o = object.get();
		return o != null && o.isSingleTag();
	}

	public void remove(String tag) {
		List<String> assigned = getAssigned();
		if (assigned.removeIf(t -> t.equalsIgnoreCase(tag))) {
			store(assigned);
		}
	}

	private void store(List<String> assigned) {
		Security.instance().checkRestriction(Security.MANAGE); // tagging is for managers, in ETL and KJUB
		object.get().setTags(Tags.format(assigned));
		if (changed != null) {
			changed.run();
		}
	}

	public String getInput() {
		return input;
	}

	public void setInput(String input) {
		this.input = input;
	}
}
