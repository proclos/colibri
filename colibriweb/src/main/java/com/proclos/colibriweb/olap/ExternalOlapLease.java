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

import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.omnifaces.cdi.ViewScoped;

import io.quarkus.arc.Arc;
import jakarta.annotation.PreDestroy;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Named;

/**
 * The leases of one page on external OLAP connections ({@link ExternalOlapConnections}): while the page is open, the
 * connections it uses stay open. An OmniFaces view-scoped bean, so it ends when the page is left (OmniFaces sends an
 * unload beacon), when the view is evicted and when the session ends; {@link #release()} then returns the leases, and
 * the connections close once idle. Only this bean is OmniFaces-scoped; the modules keep JSF's view scope.
 */
@Named("externalOlapLease")
@ViewScoped
public class ExternalOlapLease implements Serializable {

	private static final long serialVersionUID = 1L;

	private static final Logger log = LogManager.getLogger(ExternalOlapLease.class);

	/** The holder identity in {@link ExternalOlapConnections}: stable across serialization of the bean. */
	private final String holder = UUID.randomUUID().toString();
	private final Set<ExternalOlapConnections.Key> keys = new HashSet<>();

	/** Takes a lease on the key's connection for this page (once per key). */
	public synchronized void hold(ExternalOlapConnections.Key key) {
		if (keys.add(key)) {
			ExternalOlapConnections.getInstance().acquire(key, holder);
			log.debug("Page lease " + holder + " holds external OLAP connection " + key.id());
		}
	}

	@PreDestroy
	public synchronized void release() {
		if (!keys.isEmpty()) {
			log.debug("Page lease " + holder + " released " + keys.size() + " external OLAP connection(s)");
			ExternalOlapConnections.getInstance().release(holder);
			keys.clear();
		}
	}

	/**
	 * Takes a lease for the page of the current JSF request, if there is one; outside JSF (REST, ETL executions) it does
	 * nothing: those use the connection for the length of their call.
	 */
	public static void holdForCurrentPage(ExternalOlapConnections.Key key) {
		if (key == null || FacesContext.getCurrentInstance() == null) {
			return;
		}
		try {
			Arc.container().instance(ExternalOlapLease.class).get().hold(key);
		} catch (RuntimeException e) {
			log.debug("No page to hold external OLAP connection " + key.id() + ": " + e.getMessage());
		}
	}
}
