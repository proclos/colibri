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

import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/** Closes idle external OLAP connections every minute, and all of them when the application stops. */
@ApplicationScoped
public class ExternalOlapSweeper {

	@Scheduled(every = "60s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
	void sweep() {
		ExternalOlapConnections.getInstance().sweep();
	}

	void onStop(@Observes ShutdownEvent event) {
		ExternalOlapConnections.getInstance().closeAll();
	}
}
