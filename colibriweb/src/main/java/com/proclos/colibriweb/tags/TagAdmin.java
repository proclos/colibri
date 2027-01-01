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

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.proclos.colibriweb.system.Security;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * The tag list in the administration (tagAdmin.xhtml): the tags with the number of objects that carry each, adding
 * and deleting, and the words that are still on objects although they are no longer in the list.
 */
@Named("tagAdmin")
@ViewScoped
public class TagAdmin implements Serializable {

	private static final long serialVersionUID = 1L;

	/** A word and the number of objects that carry it. */
	public record Usage(String name, int count) {
	}

	@Inject
	transient TagService service;

	@Inject
	transient Security security;

	private String newName;
	private transient List<Usage> tags;
	private transient List<Usage> orphans;

	private void load() {
		if (tags != null) {
			return;
		}
		Map<String, Integer> usage = service.usage();
		List<String> offered = service.offered();
		tags = new ArrayList<>();
		for (String tag : offered) {
			tags.add(new Usage(tag, usage.getOrDefault(tag, 0)));
		}
		orphans = new ArrayList<>();
		usage.forEach((word, count) -> {
			if (!Tags.contains(offered, word)) {
				orphans.add(new Usage(word, count));
			}
		});
	}

	private void changed() {
		tags = null;
		orphans = null;
	}

	/** The tag list, in alphabetical order. */
	public List<Usage> getTags() {
		load();
		return tags;
	}

	/** Words on objects that are not in the tag list (deleted tags, tags of imported objects). */
	public List<Usage> getOrphans() {
		load();
		return orphans;
	}

	public boolean isCanEdit() {
		return security.hasManagePermission();
	}

	public void add() {
		create(newName);
		newName = null;
	}

	/** Puts a word that is still on objects back into the list. */
	public void restore(String name) {
		create(name);
	}

	private void create(String name) {
		try {
			service.create(name);
			changed();
		} catch (IllegalArgumentException e) {
			FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, e.getMessage(), e.getMessage()));
		}
	}

	public void delete(String name) {
		service.delete(name);
		changed();
	}

	public void removeEverywhere(String name) {
		int n = service.removeEverywhere(name);
		changed();
		String message = "\"" + name + "\" removed from " + n + " object" + (n == 1 ? "" : "s");
		FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_INFO, message, message));
	}

	public String getNewName() {
		return newName;
	}

	public void setNewName(String newName) {
		this.newName = newName;
	}
}
