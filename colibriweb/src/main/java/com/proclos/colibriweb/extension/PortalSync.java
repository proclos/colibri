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

package com.proclos.colibriweb.extension;

import java.util.List;

import jakarta.persistence.EntityManager;

/**
 * Backup and restore of the portal's groups with their members (SyncJob's "portal entities", the PAD backup). Provided
 * by the scope {@code pad}; without it, {@link NoPortalSync} refuses both.
 */
public interface PortalSync {

	/** The active groups (only those named in {@code groups}, or all with their members' data when it is empty), compressed XML. */
	byte[] backup(EntityManager entityManager, List<String> groups) throws Exception;

	/** Restores a {@link #backup}; {@code removeOutdated} deletes the groups the backup does not hold. Runs in the caller's transaction. */
	void restore(EntityManager entityManager, byte[] data, boolean removeOutdated) throws Exception;
}
