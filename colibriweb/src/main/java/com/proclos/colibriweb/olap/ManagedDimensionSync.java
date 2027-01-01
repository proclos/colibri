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

package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.persistence.EntityManager;

/**
 * Stores the managed dimensions a KJUB connection lacks: one per dimension of its database. The KJUB project page
 * does that when a connection is selected ({@code ConnectionEditor.checkDimensions}); a connection set up in the ETL
 * part (an external server's) or through the ETL API has none until then, and a View opened on it first needs them
 * ({@link Connection#managedDimension}). In a transaction of its own, so it works from any caller.
 */
public final class ManagedDimensionSync {

	private ManagedDimensionSync() {
	}

	/**
	 * Stores the missing managed dimensions of the connection and returns them (detached, with their ids). Nothing for
	 * a connection not stored yet.
	 */
	public static synchronized List<ManagedDimension> addMissing(Connection connection) throws Exception {
		if (connection.getId() == null) {
			return List.of();
		}
		IDatabase database = connection.getDatabase(); // outside the transaction: may reach a server
		if (database == null) { // until 2026-12-17 a NullPointerException ("…getDimensions(boolean)… is null")
			throw new IllegalStateException("database '" + connection.getDatabaseName() + "' of connection " + connection.getName()
					+ " not found on its OLAP server (an unresolved ${variable} in its name, or not created yet)");
		}
		IDimension[] dimensions = database.getDimensions(false);
		return QuarkusTransaction.requiringNew().call(() -> {
			EntityManager em = Arc.container().instance(EntityManager.class).get();
			Connection stored = em.find(Connection.class, connection.getId());
			if (stored == null) {
				return List.<ManagedDimension> of();
			}
			Set<String> present = stored.getDimensions().stream().map(ManagedDimension::getName).collect(Collectors.toSet());
			List<ManagedDimension> added = new ArrayList<>();
			for (IDimension d : dimensions) {
				if (present.add(d.getName())) {
					ManagedDimension md = new ManagedDimension();
					md.setConnection(stored);
					md.setName(d.getName());
					md.setFriendlyName(d.getName());
					em.persist(md);
					stored.getDimensions().add(md);
					added.add(md);
				}
			}
			return added;
		});
	}
}
