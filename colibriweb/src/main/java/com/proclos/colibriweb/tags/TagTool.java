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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.proclos.colibriweb.system.config.CurrentProject;

import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/** For the templates: an object's stored words as a list (the Tags column of the lists), and the tag cloud. Reads the tag list once per request. */
@Named("tagTool")
@RequestScoped
@Unremovable
public class TagTool {

	/** A tag of the cloud: its name, the number of objects, and a size step from 0 (fewest) to 4 (most). */
	public record CloudTag(String name, int count, int weight) {
	}

	@Inject
	CurrentProject currentProject;

	private List<String> offered;
	private final Map<String, List<CloudTag>> clouds = new HashMap<>();

	public List<String> list(String stored) {
		return Tags.parse(stored);
	}

	/** Whether a word on an object is a tag of the list; a former label and a deleted tag are not. */
	public boolean offered(String word) {
		if (offered == null) {
			offered = TagService.instance().offered();
		}
		return Tags.contains(offered, word);
	}

	/**
	 * The tag cloud of one kind of object (the kinds of {@link TagService#usageOf}): every tag of the list that is on at
	 * least one of them, within the active project if there is one.
	 */
	public List<CloudTag> cloud(String kind) {
		return clouds.computeIfAbsent(kind, this::computeCloud); // a template asks several times while it renders
	}

	private List<CloudTag> computeCloud(String kind) {
		Long projectId = currentProject.getProject() != null ? currentProject.getProject().getId() : null;
		Map<String, Integer> usage = TagService.instance().usageOf(kind, projectId);
		usage.keySet().removeIf(word -> !offered(word));
		int max = usage.values().stream().mapToInt(Integer::intValue).max().orElse(1);
		List<CloudTag> result = new ArrayList<>();
		usage.forEach((name, count) -> result.add(new CloudTag(name, count, max <= 1 ? 0 : Math.round(4f * (count - 1) / (max - 1)))));
		return result;
	}
}
