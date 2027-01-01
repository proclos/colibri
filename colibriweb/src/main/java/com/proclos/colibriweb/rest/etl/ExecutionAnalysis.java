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

package com.proclos.colibriweb.rest.etl;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.ExecutionLogInterceptor;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Follows an execution and analyses its log: {@code GET /api/etl/executions/{id}/progress} and {@code /analysis}, and the ETL
 * MCP server's {@code watch_execution} and {@code analyze_log}. Who may read the execution is checked by {@link ExecutionResource}.
 */
@ApplicationScoped
public class ExecutionAnalysis {

	/** Messages read of one log at most. */
	static final int MAX_LOG_MESSAGES = 200_000;

	@Inject
	EtlRestSupport support;

	@Inject
	ExecutionResource executions;

	/** Waits until the execution ends, a new error comes or the time is over, then tells where it is; {@code after}: the last answer's. */
	public EtlPayloads.ExecutionProgress progress(Long id, Integer wait_seconds, Long after) throws Exception {
		int seconds = wait_seconds == null || wait_seconds < 0 ? 30 : Math.min(wait_seconds, 300);
		long deadline = System.currentTimeMillis() + seconds * 1000L;
		long cursor = after == null ? 0 : after;
		EtlPayloads.Execution e = (EtlPayloads.Execution) executions.get(id, false, null).getEntity();
		while (!e.finished && System.currentTimeMillis() < deadline && newErrors(id, cursor) == 0) {
			try {
				Thread.sleep(1000);
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				break;
			}
			e = (EtlPayloads.Execution) executions.get(id, false, null).getEntity();
		}
		EtlPayloads.Execution ex = e;
		ExecutionLogInterceptor.flush();
		Map<String, Long> counts = QuarkusTransaction.requiringNew().call(() -> {
			Map<String, Long> m = new HashMap<>();
			for (Object[] r : support.em().createQuery("select m.type, count(m) from ExecutionMessage m where m.executionInfo.id = :id group by m.type",
					Object[].class).setParameter("id", id).getResultList()) {
				m.merge(String.valueOf(r[0]).toUpperCase(), (Long) r[1], Long::sum);
			}
			return m;
		});
		Instant end = ex.stopped != null ? ex.stopped : Instant.now();
		double runtime = ex.started != null ? Duration.between(ex.started, end).toMillis() : 0;
		StringBuilder out = new StringBuilder();
		out.append("Execution ").append(id).append(": ").append(ex.project).append('.').append(ex.scope).append('.').append(ex.name).append(", ")
				.append(ex.finished ? ex.status : "running").append(", ").append(ex.finished ? "ran " : "running for ").append(LogAnalysis.duration(runtime))
				.append(", by ").append(ex.user != null ? ex.user : "the scheduler").append('\n');
		out.append("Messages: ").append(counts.getOrDefault("ERROR", 0L) + counts.getOrDefault("FATAL", 0L)).append(" errors, ")
				.append(counts.getOrDefault("WARN", 0L)).append(" warnings, ").append(counts.getOrDefault("INFO", 0L)).append(" infos\n");
		// steps
		String now = ex.finished ? null : latestLocator(id);
		List<EtlPayloads.ExecutionDetail> details = executions.details(id);
		List<String> loadsDone = details.stream().filter(d -> "loads".equals(d.scope) || (d.locator != null && d.locator.contains(".loads."))).map(d -> d.locator)
				.toList();
		if (!ex.finished) {
			out.append("Now: ").append(now != null ? now : "starting").append('\n');
		}
		Integer planned = "jobs".equals(ex.scope) ? plannedLoads(ex.project, ex.name) : null;
		out.append("Loads done: ").append(loadsDone.size()).append(planned != null ? " of " + planned : "")
				.append(loadsDone.isEmpty() ? "" : " (last: " + loadsDone.get(loadsDone.size() - 1) + ")").append('\n');
		// new warnings and errors
		long last = cursor;
		Page<EtlPayloads.LogEntry> fresh = executions.log(id, "WARN", null, cursor, null, null, 0, 20);
		if (!fresh.items.isEmpty()) {
			out.append("\nNew warnings and errors").append(fresh.total > fresh.items.size() ? " (" + fresh.total + ", the first 20)" : "").append(":\n");
			for (EtlPayloads.LogEntry m : fresh.items) {
				out.append("- ").append(m.level).append(' ').append(m.locator != null ? m.locator + ": " : "").append(oneLine(m.message, 300)).append('\n');
			}
		}
		Page<EtlPayloads.LogEntry> lastWarn = executions.log(id, "WARN", null, cursor, null, null, (int) Math.max(0, fresh.total - 1), 1);
		if (!lastWarn.items.isEmpty()) {
			last = Math.max(last, lastWarn.items.get(0).id);
		}
		// against earlier runs
		Baseline baseline = baseline(ex);
		out.append('\n').append(comparison(ex, runtime, counts, baseline));
		out.append("\nCursor for the next call: after=").append(last).append(ex.finished ? " (ended)" : "");
		EtlPayloads.ExecutionProgress p = new EtlPayloads.ExecutionProgress();
		p.execution = ex;
		p.runtime = (long) runtime;
		p.usualRuntime = median(baseline) == null ? null : median(baseline).longValue();
		p.lastGoodExecution = baseline.good().isEmpty() ? null : baseline.good().get(0).id;
		p.errors = counts.getOrDefault("ERROR", 0L) + counts.getOrDefault("FATAL", 0L);
		p.warnings = counts.getOrDefault("WARN", 0L);
		p.infos = counts.getOrDefault("INFO", 0L);
		p.runningNow = now;
		p.loadsDone = loadsDone.size();
		p.loadsPlanned = planned;
		p.messages = fresh.items;
		p.newMessages = fresh.total;
		p.after = last;
		p.report = out.toString();
		return p;
	}

	private static String oneLine(String s, int max) {
		String t = s == null ? "" : s.trim().replaceAll("\\s+", " ");
		return t.length() > max ? t.substring(0, max - 1) + "…" : t;
	}

	private long newErrors(Long id, long after) throws Exception {
		ExecutionLogInterceptor.flush();
		return executions.log(id, "ERROR", null, after, null, null, 0, 1).total;
	}

	private String latestLocator(Long id) {
		return QuarkusTransaction.requiringNew().call(() -> {
			List<String> l = support.em().createQuery("select m.locator from ExecutionMessage m where m.executionInfo.id = :id and m.locator is not null order by m.id desc",
					String.class).setParameter("id", id).setMaxResults(1).getResultList();
			return l.isEmpty() ? null : l.get(0);
		});
	}

	/** How many loads a job runs (its tree, ExternalJob calls and Groovy not counted), or null. */
	private Integer plannedLoads(String project, String job) {
		try {
			return QuarkusTransaction.requiringNew().call(() -> {
				Project p = support.project(project);
				Map<String, JobCheck.JobInfo> jobs = new HashMap<>();
				for (var j : p.getJobs()) {
					if (Boolean.TRUE.equals(j.getActive())) {
						jobs.put(j.getName(), JobCheck.JobInfo.parse(j.getName(), j.getType(), j.getComponentXML()));
					}
				}
				return countLoads(jobs, job, new HashSet<>());
			});
		} catch (Exception e) {
			return null;
		}
	}

	private static Integer countLoads(Map<String, JobCheck.JobInfo> jobs, String job, Set<String> seen) {
		JobCheck.JobInfo j = jobs.get(job);
		if (j == null || !seen.add(job) || "Groovy".equals(j.type()) || j.loopSource() != null) {
			return null;
		}
		int n = 0;
		for (JobCheck.Step s : j.steps()) {
			if ("job".equals(s.kind())) {
				JobCheck.JobInfo sub = jobs.get(s.name());
				if (sub != null && "ExternalJob".equals(sub.type())) {
					continue;
				}
				Integer k = countLoads(jobs, s.name(), seen);
				if (k == null) {
					return null;
				}
				n += k;
			} else {
				n++;
			}
		}
		return n;
	}

	/** The baseline: earlier runs of the same component without errors (newest first), and the run just before. */
	private record Baseline(List<EtlPayloads.Execution> good, EtlPayloads.Execution previous) {
	}

	private Baseline baseline(EtlPayloads.Execution e) {
		if (e.started == null || e.project == null) {
			return new Baseline(List.of(), null);
		}
		String before = e.started.minusMillis(1).toString();
		List<EtlPayloads.Execution> all = executions.list(e.project, e.scope, e.name, null, null, before, null, 0, 30).items.stream()
				.filter(x -> x.finished && Objects.equals(x.executionType, e.executionType) && !x.id.equals(e.id)).toList();
		List<EtlPayloads.Execution> good = all.stream().filter(x -> (x.errors == null || x.errors == 0) && (x.statusCode == null || x.statusCode < 30)).limit(5)
				.toList();
		return new Baseline(good, all.isEmpty() ? null : all.get(0));
	}

	/** The usual runtime in ms: the median of the last runs without errors, null without one. */
	private static Double median(Baseline b) {
		List<Double> times = b.good().stream().filter(x -> x.started != null && x.stopped != null)
				.map(x -> (double) Duration.between(x.started, x.stopped).toMillis()).sorted().toList();
		return times.isEmpty() ? null : times.get(times.size() / 2);
	}

	private static String comparison(EtlPayloads.Execution e, double runtime, Map<String, Long> counts, Baseline b) {
		if (b.previous() == null) {
			return "No earlier run to compare with.\n";
		}
		StringBuilder out = new StringBuilder();
		if (b.good().isEmpty()) {
			out.append("No earlier run without errors; the previous one (").append(b.previous().id).append(", ").append(b.previous().started).append(") ended ")
					.append(b.previous().status).append(".\n");
			return out.toString();
		}
		EtlPayloads.Execution last = b.good().get(0);
		if (!b.previous().id.equals(last.id)) {
			out.append("The previous run (").append(b.previous().id).append(", ").append(b.previous().started).append(") ended ").append(b.previous().status)
					.append("; compared with the last run without errors.\n");
		}
		Double median = median(b);
		if (median != null) {
			out.append("Usually (median of ").append(b.good().size()).append(" runs without errors): ").append(LogAnalysis.duration(median)).append("; this one ")
					.append(e.finished ? "" : "so far ").append(LogAnalysis.duration(runtime));
			if (median > 0 && runtime > 1.5 * median && runtime - median > 30_000) {
				out.append(" (").append(Math.round(runtime / median * 10) / 10.0).append("×)");
			}
			out.append(".\n");
		}
		out.append("Last run without errors (").append(last.id).append(", ").append(last.started).append("): ").append(last.warnings != null ? last.warnings : 0)
				.append(" warnings; this one ").append(counts.getOrDefault("WARN", 0L)).append(".\n");
		return out.toString();
	}

	/** The log's messages grouped by pattern, against the last run without errors. */
	public EtlPayloads.LogAnalysisResult analyze(Long id, String level, String component, String text, boolean compare) throws Exception {
		EtlPayloads.Execution e = (EtlPayloads.Execution) executions.get(id, false, null).getEntity();
		String lvl = level == null || level.isBlank() ? "WARN" : level.trim().toUpperCase();
		List<LogAnalysis.Message> all = messages(id, MAX_LOG_MESSAGES + 1);
		boolean complete = all.size() <= MAX_LOG_MESSAGES;
		if (!complete) {
			all = all.subList(0, MAX_LOG_MESSAGES);
		}
		String comp = component == null || component.isBlank() ? null : component.trim().toLowerCase();
		String find = text == null || text.isBlank() ? null : text.trim().toLowerCase();
		List<LogAnalysis.Message> filtered = all.stream().filter(m -> comp == null || (m.locator() != null && m.locator().toLowerCase().contains(comp)))
				.filter(m -> find == null || (m.text() != null && m.text().toLowerCase().contains(find))).toList();
		StringBuilder out = new StringBuilder();
		if (comp != null || find != null) {
			out.append("Filtered: ").append(comp != null ? "steps containing '" + component.trim() + "' " : "").append(find != null ? "text '" + text.trim() + "'" : "")
					.append('\n');
		}
		List<LogAnalysis.Step> steps = executions.details(id).stream().filter(d -> comp == null || (d.locator != null && d.locator.toLowerCase().contains(comp)))
				.map(d -> new LogAnalysis.Step(d.locator, d.runtime, d.inputRows, d.outputRows)).toList();
		Map<String, LogAnalysis.Group> baseGroups = null;
		String baseText = null;
		EtlPayloads.LogAnalysisResult result = new EtlPayloads.LogAnalysisResult();
		if (compare) {
			Baseline b = baseline(e);
			if (!b.good().isEmpty()) {
				EtlPayloads.Execution base = b.good().get(0);
				List<LogAnalysis.Message> bm = messages(base.id, MAX_LOG_MESSAGES).stream()
						.filter(m -> comp == null || (m.locator() != null && m.locator().toLowerCase().contains(comp)))
						.filter(m -> find == null || (m.text() != null && m.text().toLowerCase().contains(find))).toList();
				baseGroups = LogAnalysis.groups(bm, lvl);
				result.comparedWith = base.id;
				baseText = "the last run without errors (" + base.id + ", " + base.started + ")"
						+ (!b.previous().id.equals(base.id) ? "; the previous run " + b.previous().id + " ended " + b.previous().status : "");
			} else if (b.previous() != null) {
				baseText = "earlier runs: none without errors (the previous one, " + b.previous().id + ", ended " + b.previous().status + "); not compared";
			}
		}
		out.append('\n').append(LogAnalysis.report(filtered, complete, steps, lvl, baseGroups, baseText));
		Map<String, LogAnalysis.Group> groups = LogAnalysis.groups(filtered, lvl);
		Map<String, LogAnalysis.Group> before = baseGroups;
		result.execution = e;
		result.messages = filtered.size();
		result.complete = complete;
		result.groups = LogAnalysis.sorted(groups).stream().map(g -> {
			EtlPayloads.LogGroup dto = LogAnalysis.dto(g);
			if (before != null) {
				LogAnalysis.Group b = before.get(g.key());
				dto.countBefore = b == null ? 0 : b.count;
				dto.change = b == null ? "new" : LogAnalysis.changed(g, b) ? (g.count > b.count ? "more" : "fewer") : "same";
			}
			return dto;
		}).toList();
		result.gone = before == null ? null : LogAnalysis.sorted(before).stream().filter(b -> !groups.containsKey(b.key())).map(LogAnalysis::dto).toList();
		result.report = line(e) + "\n" + out;
		return result;
	}

	/** An execution in one line. */
	public static String line(EtlPayloads.Execution e) {
		StringBuilder out = new StringBuilder("Execution ").append(e.id).append(": ").append(e.project).append('.').append(e.scope).append('.')
				.append(e.name).append(", ").append(e.status);
		if (e.errors != null && e.errors > 0) {
			out.append(", ").append(e.errors).append(" errors");
		}
		if (e.warnings != null && e.warnings > 0) {
			out.append(", ").append(e.warnings).append(" warnings");
		}
		out.append(", started ").append(e.started);
		if (e.stopped != null) {
			out.append(", ended ").append(e.stopped);
		}
		if (e.user != null && !e.user.isBlank()) {
			out.append(", by ").append(e.user);
		}
		if (e.firstError != null && !e.firstError.isBlank()) {
			out.append("\nFirst error: ").append(oneLine(e.firstError, 500));
		}
		return out.toString();
	}

	/** An execution's messages in their order, at most {@code max}. */
	private List<LogAnalysis.Message> messages(Long id, int max) {
		ExecutionLogInterceptor.flush();
		return QuarkusTransaction.requiringNew().call(() -> support.em()
				.createQuery("select m.id, m.timestamp, m.type, m.locator, m.message from ExecutionMessage m where m.executionInfo.id = :id order by m.id", Object[].class)
				.setParameter("id", id).setMaxResults(max).getResultList().stream().map(r -> {
					String msg = (String) r[4];
					int i = msg == null ? -1 : msg.indexOf(" : ");
					return new LogAnalysis.Message((Long) r[0], r[1] != null ? Instant.ofEpochMilli((Long) r[1]) : null, (String) r[2], (String) r[3],
							i >= 0 ? msg.substring(i + 3) : msg);
				}).toList());
	}
}
