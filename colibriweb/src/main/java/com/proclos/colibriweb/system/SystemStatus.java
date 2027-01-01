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

package com.proclos.colibriweb.system;

import java.io.Serializable;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

import org.eclipse.microprofile.config.ConfigProvider;

import com.proclos.colibriweb.service.HttpSessionManager;
import com.proclos.etl.core.execution.Executor;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDatabase;
import com.proclos.etl.core.olap.ConnectionManager;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * The state of the server as the ETL admin's System page and {@code GET /api/etl/status/details} show it, from one place
 * so the two can't drift apart. JVM numbers come from Micrometer (the same as {@code /q/metrics}), with the JVM's own
 * values where a meter is missing.
 */
@ApplicationScoped
public class SystemStatus {

	@Inject
	MeterRegistry registry;

	@Inject
	TaskController taskController;

	/**
	 * The embedded engine's licence ({@code JocDriver.details()}: {@code licence.state}, holder, ends, features), or
	 * empty without the embedded driver; with the reason when it was refused (subscription-process.md §3.3).
	 */
	static java.util.Map<String, String> licence() {
		var driver = com.proclos.joc.JocDriverManager.findDriver(ConnectionManager.FLUX_URL);
		if (driver.isEmpty()) {
			return java.util.Map.of();
		}
		java.util.Map<String, String> details = new java.util.LinkedHashMap<>(driver.get().details());
		ConnectionManager.getInstance().embeddedRefusal().ifPresent(e -> {
			details.put("licence.state", e.getState());
			details.put("licence.message", e.getMessage());
		});
		return details;
	}

	/** One reading for the page; numbers that can't be read are null. */
	public record Snapshot(String version, String build, String buildTime, Instant started, Duration uptime, String javaVersion, int processors,
			Long heapUsed, Long heapMax, Long processRss, Integer threads, Double cpuLoad, int runningExecutions, int queuedExecutions,
			Integer cpuPoolActive, Integer cpuPoolSize, String olapConnector, Integer olapDatabases, Integer olapLoaded,
			java.util.Map<String, String> olapLicence, java.util.List<String> olapDriversRejected) implements Serializable {

		/** When this reading was taken. */
		public Date readAt() {
			return started == null || uptime == null ? null : Date.from(started.plus(uptime));
		}

		/** The process's CPU load in percent, or null. */
		public Integer cpuPercent() {
			return cpuLoad == null ? null : (int) Math.round(cpuLoad * 100);
		}

		public Date startedDate() {
			return started == null ? null : Date.from(started);
		}

		/** "3d 4h", "2h 5m", "7m 12s". */
		public String uptimeText() {
			if (uptime == null) {
				return null;
			}
			long s = uptime.toSeconds();
			long d = s / 86_400, h = s / 3600 % 24, m = s / 60 % 60;
			return d > 0 ? d + "d " + h + "h" : h > 0 ? h + "h " + m + "m" : m + "m " + s % 60 + "s";
		}

		/** A byte count for people: "834 B", "12.4 MB", "3.1 GB" (powers of 1024), "–" if unknown. */
		public String bytes(Long n) {
			if (n == null) {
				return "–";
			}
			if (n < 1024) {
				return n + " B";
			}
			String[] units = { "KB", "MB", "GB", "TB" };
			double size = n / 1024.0;
			int unit = 0;
			while (size >= 1024 && unit < units.length - 1) {
				size /= 1024;
				unit++;
			}
			return String.format(java.util.Locale.ROOT, "%.1f %s", size, units[unit]);
		}

		/** Heap used in percent of the maximum, or null. */
		public Integer heapPercent() {
			return heapUsed == null || heapMax == null || heapMax <= 0 ? null : (int) Math.round(heapUsed * 100.0 / heapMax);
		}
	}

	/** The sessions of one user, latest login first. */
	public record UserSessions(String name, int sessions, Date latestLogin, List<String> sessionIds) implements Serializable {
	}

	public Snapshot snapshot() {
		Runtime runtime = Runtime.getRuntime();
		Instant started = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime());
		Long heapUsed = gaugeSum("jvm.memory.used", "heap");
		Long heapMax = gaugeSum("jvm.memory.max", "heap");
		if (heapUsed == null) {
			heapUsed = runtime.totalMemory() - runtime.freeMemory();
		}
		if (heapMax == null) {
			heapMax = runtime.maxMemory();
		}
		Double threads = gauge("jvm.threads.live");
		Double cpu = gauge("process.cpu.usage");
		Integer poolActive = null, poolSize = null;
		if (Executor.getCpuPool() instanceof ThreadPoolExecutor pool) {
			poolActive = pool.getActiveCount();
			poolSize = pool.getMaximumPoolSize();
		}
		int running = runningExecutions();
		int unfinished = Executor.getInstance().getUnfinishedExecutions().size();
		String connector = null;
		Integer databases = null, loaded = null;
		try {
			IConnection connection = ConnectionManager.getInstance().getConnection(null);
			if (connection != null) {
				connector = connection.isEmbedded() ? "fluxolap (embedded)"
						: connection.supports(com.proclos.joc.JocCapability.LOCAL_FILES) ? "fluxolap server" : "Palo server";
				IDatabase[] all = connection.getDatabases();
				databases = all.length;
				// as the OLAP API and explorer count: the engine's statistics where it has them (a fluxolap server's
				// database objects don't know what the server holds; until 2026-12-09 this read 0 there)
				java.util.Set<String> held = null;
				if (connection.supports(com.proclos.joc.JocCapability.ENGINE_STATISTICS)) {
					held = new java.util.HashSet<>();
					com.proclos.colibriweb.olap.OlapEngineStatistics stats = com.proclos.colibriweb.olap.OlapEngineStatistics
							.parse(connection.getEngineStatistics());
					if (stats != null && stats.engine() != null && stats.engine().databases() != null) {
						for (var s : stats.engine().databases()) {
							if (s.loaded()) {
								held.add(s.name());
							}
						}
					}
				}
				int n = 0;
				for (IDatabase d : all) {
					if (held == null ? d.isLoaded() : held.contains(d.getName())) {
						n++;
					}
				}
				loaded = n;
			}
		} catch (Exception e) {
			Log.debug("No OLAP state for the system page: " + e.getMessage());
		}
		return new Snapshot(applicationVersion(), taskController.getVersion(),
				taskController.getVersionDate(), started, Duration.between(started, Instant.now()), Runtime.version().toString(), processors(), heapUsed,
				heapMax, processRss(), threads == null ? null : threads.intValue(), cpu, running, Math.max(0, unfinished - running), poolActive,
				poolSize, connector, databases, loaded, licence(), com.proclos.joc.JocDriverManager.rejectedDrivers());
	}

	/** The application's version: the Maven version, which Quarkus records in the build (the build's git commit is TaskController's). */
	public static String applicationVersion() {
		return ConfigProvider.getConfig().getOptionalValue("quarkus.application.version", String.class).orElse("");
	}

	public int runningExecutions() {
		return Executor.getInstance().getRunningExecutions().size();
	}

	public int processors() {
		return Runtime.getRuntime().availableProcessors();
	}

	/** The active sessions per user, the user with the latest login first. */
	public List<UserSessions> activeUsers() {
		Map<String, List<HttpSessionManager.UserSession>> byUser = new LinkedHashMap<>();
		for (HttpSessionManager.UserSession s : taskController.getActiveUsers()) {
			byUser.computeIfAbsent(s.getName(), k -> new ArrayList<>()).add(s);
		}
		List<UserSessions> result = new ArrayList<>();
		for (Map.Entry<String, List<HttpSessionManager.UserSession>> e : byUser.entrySet()) {
			List<HttpSessionManager.UserSession> sessions = e.getValue();
			sessions.sort(Comparator.comparing(HttpSessionManager.UserSession::getDate, Comparator.nullsLast(Comparator.reverseOrder())));
			result.add(new UserSessions(e.getKey(), sessions.size(), sessions.get(0).getDate(), sessions.stream().map(HttpSessionManager.UserSession::getId).toList()));
		}
		result.sort(Comparator.comparing(UserSessions::latestLogin, Comparator.nullsLast(Comparator.reverseOrder())));
		return result;
	}

	private Double gauge(String name) {
		Gauge g = registry.find(name).gauge();
		return g == null || Double.isNaN(g.value()) ? null : g.value();
	}

	/** The sum of a JVM memory gauge over its pools of one area (heap, nonheap); null if Micrometer has none. */
	private Long gaugeSum(String name, String area) {
		var gauges = registry.find(name).tag("area", area).gauges();
		if (gauges.isEmpty()) {
			return null;
		}
		double sum = 0;
		for (Gauge g : gauges) {
			double v = g.value();
			if (Double.isNaN(v) || v < 0) {
				return null; // a pool without a maximum (-1): no total
			}
			sum += v;
		}
		return (long) sum;
	}

	/** The process's resident memory (Linux, /proc/self/status VmRSS); null elsewhere. */
	private static Long processRss() {
		try {
			for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
				if (line.startsWith("VmRSS:")) {
					return Long.parseLong(line.replaceAll("[^0-9]", "")) * 1024;
				}
			}
		} catch (Exception e) {
			// not Linux
		}
		return null;
	}
}
