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

/**
 * An object that carries tags: words from the global tag list ({@link Tag}), stored on the object as one text
 * ({@link Tags}), not as references. A tag deleted from the list therefore stays on the object.
 */
public interface ITaggable {

	/** The tags as stored: separated by ", ", null if there are none. */
	String getTags();

	void setTags(String tags);

	/** Whether the object carries at most one tag (dynamic elements, composite attributes). */
	default boolean isSingleTag() {
		return false;
	}
}
