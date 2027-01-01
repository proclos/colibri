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

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ImportException;

import io.quarkus.arc.DefaultBean;
import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;

/** {@link PortalSync} where the scope {@code pad} is absent: there are no portal data to back up or restore. */
@DefaultBean
@Unremovable // looked up through Extensions, which ArC can't see
@ApplicationScoped
public class NoPortalSync implements PortalSync {

	static final String MESSAGE = "Portal data need the scope pad, which this installation does not have";

	@Override
	public byte[] backup(EntityManager entityManager, List<String> groups) throws ExportException {
		throw new ExportException(MESSAGE);
	}

	@Override
	public void restore(EntityManager entityManager, byte[] data, boolean removeOutdated) throws ImportException {
		throw new ImportException(MESSAGE);
	}
}
