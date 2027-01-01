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

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ReadControl;

import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * The OLAP reads of the REST APIs ({@code /api/olap/data}, {@code /api/client/v1}): registered in {@link OlapReadRegistry} with the
 * API time limit ({@value OlapReadRegistry#API_LIMIT}), and cancelled when the client closes the connection -- checked once a
 * second (Vert.x reports a closed connection on the response; nginx closes its upstream connection when its client gives up or
 * its own timeout passes). A stopped read is logged and kept for the explorer, then rethrown for the caller to answer.
 */
@ApplicationScoped
public class ApiReads {

	private static final ScheduledExecutorService watcher = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "olap-api-read-watch");
		t.setDaemon(true);
		return t;
	});

	@Inject
	CurrentVertxRequest currentRequest;

	/** The work of a read, given its control; may throw what the work throws. */
	@FunctionalInterface
	public interface Work<T, E extends Exception> {
		T apply(ReadControl control) throws E;
	}

	/** Runs {@code work} with the control of a registered read; {@link OlapReadCancelledException} when the read was stopped. */
	public <T, E extends Exception> T run(OlapReadRegistry.Source source, String user, String project, String target, String cube, Work<T, E> work)
			throws E {
		try (OlapReadRegistry.Read read = OlapReadRegistry.getInstance().start(source, user, null, project, target, cube, OlapReadRegistry.apiLimit(),
				null)) {
			ScheduledFuture<?> watch = watchClient(read.getControl());
			try {
				return work.apply(read.getControl());
			} catch (OlapReadCancelledException e) {
				read.stopped(e);
				throw e;
			} finally {
				if (watch != null) {
					watch.cancel(false);
				}
			}
		}
	}

	private ScheduledFuture<?> watchClient(ReadControl control) {
		RoutingContext context = currentRequest != null ? currentRequest.getCurrent() : null;
		if (context == null) {
			return null;
		}
		HttpServerResponse response = context.response();
		return watcher.scheduleWithFixedDelay(() -> {
			if (response.closed()) {
				control.cancel(OlapReadRegistry.BY_CLIENT_GONE);
			}
		}, 1, 1, TimeUnit.SECONDS);
	}

	/** The message of a stopped API read: the limit and the setting that sets it, or who cancelled it. */
	public static String message(OlapReadCancelledException e) {
		if (e.timedOut()) {
			return "OLAP read stopped after " + e.getElapsed().toSeconds() + " s (limit " + OlapReadRegistry.API_LIMIT + "=" + e.getLimit().toSeconds() + "s)";
		}
		return "OLAP read cancelled by " + e.getCancelledBy();
	}
}
