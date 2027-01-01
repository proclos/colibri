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

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.config.Settings;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ReadControl;

import jakarta.faces.context.FacesContext;

/**
 * The OLAP reads of user requests that are running now, each with its {@link ReadControl} (time limit and cancel), and the last
 * ones that were stopped. Interactive reads (KJUB views, dashboards, the portal) stop after {@value #INTERACTIVE_LIMIT}, reads
 * through the REST APIs after {@value #API_LIMIT}; ETL reads don't come here. A session that starts a read of a view or a
 * dashboard widget it already has one running for cancels the older one first (a second click, a reload), and a session's
 * reads are cancelled when it ends. The OLAP explorer lists the running reads and can cancel them.
 */
public final class OlapReadRegistry {

	/** The setting of the interactive time limit (a duration: {@code 120s}, {@code 2m}, {@code PT2M}; {@code 0} = none). */
	public static final String INTERACTIVE_LIMIT = "colibri.olap.read.timeout";
	/** The setting of the REST API time limit, same format. */
	public static final String API_LIMIT = "colibri.olap.api.read.timeout";

	private static final Duration DEFAULT_INTERACTIVE_LIMIT = Duration.ofSeconds(120);
	private static final Duration DEFAULT_API_LIMIT = Duration.ofSeconds(240);
	private static final int STOPPED_KEPT = 50;
	private static final Duration STOPPED_KEPT_FOR = Duration.ofHours(1);

	public static final String BY_NEWER_READ = "a newer read of the same view";
	public static final String BY_SESSION_END = "the end of the session";
	public static final String BY_ADMINISTRATOR = "an administrator";
	public static final String BY_CLIENT_GONE = "the client closing the connection";

	private static final Logger log = LogManager.getLogger(OlapReadRegistry.class);
	private static final OlapReadRegistry instance = new OlapReadRegistry();

	/** Where a read comes from. */
	public enum Source {
		VIEW("view"), DASHBOARD("dashboard"), PORTAL("portal"), REST("OLAP API"), CLIENT_API("client API"), MCP("MCP");

		private final String label;

		Source(String label) {
			this.label = label;
		}

		public String getLabel() {
			return label;
		}
	}

	/** A running read as the explorer shows it. {@code target} is the view, the dashboard and its widget, or the API path. */
	public record ReadInfo(long id, String user, String sessionId, Source source, String project, String target, String cube, Instant started,
			Duration limit) {

		public Duration running() {
			return Duration.between(started, Instant.now());
		}
	}

	/** A read stopped by its time limit or a cancel. */
	public record StoppedRead(ReadInfo read, Instant stopped, boolean timedOut, String cancelledBy, Duration elapsed) {
	}

	private final AtomicLong nextId = new AtomicLong(1);
	private final Map<Long, Read> running = new LinkedHashMap<>();
	private final Deque<StoppedRead> stopped = new ArrayDeque<>();

	public static OlapReadRegistry getInstance() {
		return instance;
	}

	/** One registered read; close it when the read has ended (try-with-resources). */
	public final class Read implements AutoCloseable {
		private final ReadInfo info;
		private final ReadControl control;
		private final String key;

		private Read(ReadInfo info, ReadControl control, String key) {
			this.info = info;
			this.control = control;
			this.key = key;
		}

		public ReadInfo getInfo() {
			return info;
		}

		/** The control to put on the read's export context ({@code OlapUtil.setReadControl}). */
		public ReadControl getControl() {
			return control;
		}

		/** Logs a read that was stopped and keeps it for the explorer's list. */
		public void stopped(OlapReadCancelledException e) {
			log.warn("OLAP read stopped (" + (e.timedOut() ? "time limit " + seconds(info.limit()) + " s" : "cancelled by " + e.getCancelledBy()) + "): "
					+ info.source().getLabel() + " " + info.target() + ", cube " + info.cube() + ", project " + info.project() + ", user " + info.user()
					+ ", after " + seconds(e.getElapsed()) + " s");
			synchronized (OlapReadRegistry.this) {
				stopped.addFirst(new StoppedRead(info, Instant.now(), e.timedOut(), e.getCancelledBy(), e.getElapsed()));
				while (stopped.size() > STOPPED_KEPT) {
					stopped.removeLast();
				}
			}
		}

		@Override
		public void close() {
			synchronized (OlapReadRegistry.this) {
				running.remove(info.id());
			}
		}
	}

	/**
	 * Registers a read and creates its control. {@code key} identifies the view or widget within the session ({@code null}: no
	 * such check); a read of the same session and key still running is cancelled first.
	 */
	public Read start(Source source, String user, String sessionId, String project, String target, String cube, Duration limit, String key) {
		ReadControl control = new ReadControl(limit);
		ReadInfo info = new ReadInfo(nextId.getAndIncrement(), user, sessionId, source, project, target, cube, control.getStarted(), control.getTimeout());
		Read read = new Read(info, control, key);
		List<Read> older = new ArrayList<>();
		synchronized (this) {
			if (sessionId != null && key != null) {
				for (Read r : running.values()) {
					if (sessionId.equals(r.info.sessionId()) && key.equals(r.key)) {
						older.add(r);
					}
				}
			}
			running.put(info.id(), read);
		}
		older.forEach(r -> r.control.cancel(BY_NEWER_READ));
		return read;
	}

	public synchronized List<ReadInfo> running() {
		return running.values().stream().map(r -> r.info).toList();
	}

	/** The last stopped reads, newest first, at most {@value #STOPPED_KEPT}, none older than an hour. */
	public synchronized List<StoppedRead> stopped() {
		Instant oldest = Instant.now().minus(STOPPED_KEPT_FOR);
		stopped.removeIf(s -> s.stopped().isBefore(oldest));
		return new ArrayList<>(stopped);
	}

	/** Cancels a running read; false if there is none with this id (any more). */
	public boolean cancel(long id, String by) {
		Read read;
		synchronized (this) {
			read = running.get(id);
		}
		if (read == null) {
			return false;
		}
		read.control.cancel(by);
		return true;
	}

	/** Cancels every read of a session (logout, session timeout). */
	public void cancelSession(String sessionId, String by) {
		List<Read> reads;
		synchronized (this) {
			reads = running.values().stream().filter(r -> sessionId.equals(r.info.sessionId())).toList();
		}
		reads.forEach(r -> r.control.cancel(by));
	}

	/** The time limit of KJUB views, dashboards and the portal. */
	public static Duration interactiveLimit() {
		return limit(INTERACTIVE_LIMIT, DEFAULT_INTERACTIVE_LIMIT);
	}

	/** The time limit of reads through the REST APIs. */
	public static Duration apiLimit() {
		return limit(API_LIMIT, DEFAULT_API_LIMIT);
	}

	private static Duration limit(String key, Duration fallback) {
		String value = Settings.getInstance().getExternalProperties().getProperty(key, null);
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return parseDuration(value);
		} catch (IllegalArgumentException e) {
			log.warn("Setting " + key + "=" + value + " is not a duration, using " + seconds(fallback) + " s");
			return fallback;
		}
	}

	/** {@code 120s}, {@code 500ms}, {@code 2m}, {@code 1h}, {@code 120} (seconds) or ISO-8601 ({@code PT2M}); zero = no limit. */
	public static Duration parseDuration(String value) {
		String v = value.trim().toLowerCase();
		try {
			if (v.startsWith("pt") || v.startsWith("p")) {
				return Duration.parse(v.toUpperCase());
			}
			if (v.endsWith("ms")) {
				return Duration.ofMillis(Long.parseLong(v.substring(0, v.length() - 2).trim()));
			}
			char unit = v.charAt(v.length() - 1);
			if (Character.isDigit(unit)) {
				return Duration.ofSeconds(Long.parseLong(v));
			}
			long amount = Long.parseLong(v.substring(0, v.length() - 1).trim());
			return switch (unit) {
				case 's' -> Duration.ofSeconds(amount);
				case 'm' -> Duration.ofMinutes(amount);
				case 'h' -> Duration.ofHours(amount);
				default -> throw new IllegalArgumentException(value);
			};
		} catch (NumberFormatException | DateTimeParseException | StringIndexOutOfBoundsException e) {
			throw new IllegalArgumentException(value, e);
		}
	}

	/** The HTTP session of the current JSF request, {@code null} outside one (worker threads pass it on themselves). */
	public static String currentSessionId() {
		FacesContext faces = FacesContext.getCurrentInstance();
		return faces == null ? null : faces.getExternalContext().getSessionId(false);
	}

	/**
	 * The browser tab of the current request (the JSF client window), or null outside a request or without one. Part of a read's
	 * key, so that the same view open in two tabs of a session doesn't cancel its own reads (security audit F4).
	 */
	public static String currentWindowId() {
		FacesContext faces = FacesContext.getCurrentInstance();
		if (faces == null || faces.getExternalContext().getClientWindow() == null) {
			return null;
		}
		return faces.getExternalContext().getClientWindow().getId();
	}

	/** What a KJUB view, a dashboard widget or the portal shows in place of the data of a stopped read. */
	public static String userMessage(OlapReadCancelledException e) {
		if (e.timedOut()) {
			return "The query took longer than " + seconds(e.getLimit())
					+ " s and was stopped. Narrow the selection (fewer elements, a shorter period) or ask the view's owner.";
		}
		return "The query was cancelled by " + e.getCancelledBy() + ".";
	}

	/** Whole seconds, or with one decimal below 10 s ("0.3"): limits under a second are for tests, but then readable. */
	private static String seconds(Duration d) {
		if (d == null) {
			return "0";
		}
		return d.toSeconds() >= 10 || d.toMillis() % 1000 == 0 ? String.valueOf(d.toSeconds())
				: String.format(java.util.Locale.ROOT, "%.1f", d.toMillis() / 1000.0);
	}
}
