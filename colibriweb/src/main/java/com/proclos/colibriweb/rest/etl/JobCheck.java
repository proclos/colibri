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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

/**
 * The static check of a job for the ETL MCP server (plan ai-mcp-integration §6.4): the job's tree as it runs, what
 * each load writes, and the problems of order (a cube load before the loads of its dimensions, a dimension load in mode
 * create after its cubes' loads), of parallel steps writing the same object, cycles, and dimensions that only another
 * project builds. Kept free of database and OLAP calls: the caller describes the loads and jobs.
 */
final class JobCheck {

	/** What a load writes: a dimension or a cube of a database (null: anything else, or unknown). */
	record LoadInfo(String name, String type, String database, String target, boolean createMode, List<String> cubeDimensions) {

		boolean dimension() {
			return "Dimension".equals(type);
		}

		boolean cube() {
			return "Cube".equals(type);
		}

		/**
		 * A load from its XML; {@code databases}: the project's OLAP connections → their database; {@code existingCube}: the
		 * dimensions of the cube as it exists (null: unknown).
		 */
		static LoadInfo parse(String name, String type, String xml, Map<String, String> databases, CubeDims existingCube) {
			Element root;
			try {
				root = XMLUtil.stringTojdom(xml);
			} catch (Exception e) {
				return new LoadInfo(name, type, null, null, false, null);
			}
			Element conn = root.getChild("connection");
			String db = conn != null ? databases.get(conn.getAttributeValue("nameref")) : null;
			if ("Dimension".equals(type)) {
				Element dim = root.getChild("dimension");
				String target = dim != null && dim.getAttributeValue("name") != null ? dim.getAttributeValue("name").trim() : name;
				Element elements = dim != null ? dim.getChild("elements") : null;
				boolean create = elements != null && "create".equals(elements.getAttributeValue("mode"));
				return new LoadInfo(name, type, db, target, create, null);
			}
			if ("Cube".equals(type)) {
				Element cube = root.getChild("cube");
				String target = cube != null && cube.getAttributeValue("name") != null ? cube.getAttributeValue("name").trim() : name;
				List<String> dims = null;
				if (cube != null && cube.getChild("dimensions") != null && !cube.getChild("dimensions").getChildren("dimension").isEmpty()) {
					dims = new ArrayList<>();
					for (Element d : cube.getChild("dimensions").getChildren("dimension")) {
						// an entry without a name is a drill-through column, no dimension
						if (d.getAttributeValue("name") != null && !d.getAttributeValue("name").isBlank()) {
							dims.add(d.getAttributeValue("name").trim());
						}
					}
				} else if (existingCube != null && db != null) {
					dims = existingCube.of(db, target);
				}
				return new LoadInfo(name, type, db, target, false, dims);
			}
			return new LoadInfo(name, type, db, null, false, null);
		}
	}

	/** An extract or transform, by which a load's sources are followed. */
	record Source(String type, String xml) {
	}

	/**
	 * Whether a load asks for the type time but brings no calendar, so that its dimension becomes a normal one (as
	 * {@code DimensionLoad.checkCalendar}): it rebuilds the elements, and no Calendar extract is among its sources. Only what
	 * is certain: false when a source is not known here or reads another OLAP connection, whose dimension may have a calendar.
	 */
	static boolean lacksCalendar(String xml, Map<String, Source> sources, Set<String> olapConnections) {
		try {
			Element root = XMLUtil.stringTojdom(xml);
			Element dim = root.getChild("dimension");
			if (dim == null || !"time".equalsIgnoreCase(dim.getAttributeValue("type"))) {
				return false;
			}
			Element elements = dim.getChild("elements");
			if (elements == null && !dim.getChildren().isEmpty()) {
				return false; // only the steps that are named run
			}
			String mode = elements != null && elements.getAttributeValue("mode") != null ? elements.getAttributeValue("mode") : root.getAttributeValue("mode", "update");
			if (!"update".equalsIgnoreCase(mode) && !"create".equalsIgnoreCase(mode)) {
				return false; // the calendar stored so far stays
			}
			Element target = root.getChild("connection");
			String own = target != null ? target.getAttributeValue("nameref") : null;
			Deque<String> open = new ArrayDeque<>(references(root, "source"));
			Set<String> seen = new HashSet<>();
			if (open.isEmpty()) {
				return false;
			}
			while (!open.isEmpty()) {
				String name = open.pop();
				if (!seen.add(name)) {
					continue;
				}
				Source source = sources.get(name);
				if (source == null || "Calendar".equals(source.type())) {
					return false;
				}
				Element component = XMLUtil.stringTojdom(source.xml());
				if (references(component, "connection").stream().anyMatch(c -> olapConnections.contains(c) && !c.equals(own))) {
					return false;
				}
				open.addAll(references(component, "source"));
			}
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static List<String> references(Element root, String element) {
		List<String> names = new ArrayList<>();
		for (Element e : root.getDescendants(new org.jdom2.filter.ElementFilter(element))) {
			if (e.getAttributeValue("nameref") != null) {
				names.add(e.getAttributeValue("nameref"));
			}
		}
		return names;
	}

	/** The dimensions of an existing cube, or null. */
	interface CubeDims {
		List<String> of(String database, String cube);
	}

	/** A step of a job: a load or a job, run in parallel with its neighbours or not. */
	record Step(String kind, String name, boolean parallel) {
	}

	/** A job: its type, its steps; an ExternalJob's project; a loop's source. */
	record JobInfo(String name, String type, List<Step> steps, String externalProject, String loopSource, boolean olderForm) {

		static JobInfo parse(String name, String type, String xml) {
			List<Step> steps = new ArrayList<>();
			String project = null;
			String loop = null;
			boolean older = false;
			try {
				Element root = XMLUtil.stringTojdom(xml);
				// executions/execution, or (older jobs) execution directly below the job
				List<Element> list = new ArrayList<>(root.getChildren("execution"));
				older = !list.isEmpty();
				Element executions = root.getChild("executions");
				if (executions != null) {
					list.addAll(executions.getChildren("execution"));
				}
				for (Element e : list) {
					steps.add(new Step(e.getAttributeValue("type", "load"), e.getAttributeValue("nameref"), "true".equalsIgnoreCase(e.getAttributeValue("parallel"))));
				}
				project = root.getChildTextTrim("project");
				Element loops = root.getChild("loops");
				if (loops != null && loops.getChild("loop") != null) {
					loop = loops.getChild("loop").getAttributeValue("nameref");
				}
			} catch (Exception e) {
				// an unreadable job has no steps
			}
			return new JobInfo(name, type, steps, project, loop, older);
		}
	}

	/** A dimension load of another project, on a database this project uses; its name is told only to who may open that project. */
	record Elsewhere(String project, String load, String database, String dimension, boolean open) {
	}

	private final Map<String, LoadInfo> loads;
	private final Map<String, JobInfo> jobs;
	private final List<Elsewhere> elsewhere;
	/** The loads whose time dimension gets no calendar ({@link #lacksCalendar}). */
	private final Set<String> lackingCalendar;

	private final StringBuilder tree = new StringBuilder();
	/** Problems, worded once the whole job is walked (whether a load runs later is only known then). */
	private final List<java.util.function.Supplier<String>> problems = new ArrayList<>();
	private final List<String> notes = new ArrayList<>();
	private final Set<String> reachedLoads = new HashSet<>();
	private final Set<String> reachedJobs = new HashSet<>();
	/** Dimensions written so far, as database/dimension in lower case; the step (group) that wrote each. */
	private final Map<String, Integer> builtDims = new HashMap<>();
	/** Cubes loaded so far: database/cube → their dimensions. */
	private final Map<String, List<String>> loadedCubes = new HashMap<>();
	/** Objects written per parallel group. */
	private final Map<Integer, Map<String, String>> groupWrites = new HashMap<>();
	private int group;
	private boolean opaque;

	JobCheck(Map<String, LoadInfo> loads, Map<String, JobInfo> jobs, List<Elsewhere> elsewhere) {
		this(loads, jobs, elsewhere, Set.of());
	}

	JobCheck(Map<String, LoadInfo> loads, Map<String, JobInfo> jobs, List<Elsewhere> elsewhere, Set<String> lackingCalendar) {
		this.lackingCalendar = lackingCalendar;
		this.loads = loads;
		this.jobs = jobs;
		this.elsewhere = elsewhere;
	}

	private static String key(String database, String name) {
		return (database == null ? "" : database.toLowerCase(Locale.ROOT)) + "/" + (name == null ? "" : name.toLowerCase(Locale.ROOT));
	}

	/** The report on the job {@code entry}; {@code schedule}: a line on its schedule (or null). */
	String report(String entry, String schedule) {
		JobInfo root = jobs.get(entry);
		StringBuilder out = new StringBuilder("# Check of job ").append(entry).append("\n\n");
		if (root == null) {
			String convention = "by convention the default job runs the project (one sub-job for the dimensions, one per cube; with several OLAP databases one sub-job per database, each with that structure).";
			if ("default".equals(entry)) {
				return out.append("The project has no default job: ").append(convention)
						.append(jobs.isEmpty() ? " It has no jobs at all." : " Its jobs: " + String.join(", ", jobs.keySet()) + ".").toString();
			}
			return out.append("No job ").append(entry).append(" in the project.").append(jobs.containsKey("default") ? "" : " It has no default job either: " + convention)
					.toString();
		}
		walk(root, 0, new ArrayDeque<>());
		if (!"default".equals(entry) && !jobs.containsKey("default")) {
			notes.add("the project has no default job: by convention it runs the project (one sub-job for the dimensions, one per cube; with several OLAP databases one sub-job per database, each with that structure)");
		}
		List<String> unreachedLoads = loads.keySet().stream().filter(l -> !reachedLoads.contains(l)).sorted().toList();
		List<String> unreachedJobs = jobs.keySet().stream().filter(j -> !reachedJobs.contains(j)).sorted().toList();
		if (!unreachedLoads.isEmpty()) {
			String text = "loads job " + entry + " doesn't run: " + unreachedLoads + ("default".equals(entry) ? " (forgotten, or to be deactivated)" : "");
			if ("default".equals(entry)) {
				problems.add(() -> text);
			} else {
				notes.add(text);
			}
		}
		if (!unreachedJobs.isEmpty()) {
			notes.add("jobs " + entry + " doesn't run: " + unreachedJobs);
		}
		List<String> older = jobs.values().stream().filter(j -> j.olderForm() && reachedJobs.contains(j.name())).map(JobInfo::name).sorted().toList();
		if (!older.isEmpty()) {
			notes.add("jobs with their steps directly below <job> (outdated: kept only for backward compatibility, to be removed): " + older
					+ "; put them into <executions>");
		}
		if (opaque) {
			notes.add("a Groovy script decides what runs: the order after it is not checked");
		}
		out.append(problems.isEmpty() ? "**No problems found.**\n\n" : "**Problems:**\n\n");
		problems.forEach(p -> out.append("- ").append(p.get()).append('\n'));
		if (!problems.isEmpty()) {
			out.append('\n');
		}
		if (!notes.isEmpty()) {
			out.append("Notes:\n\n");
			notes.forEach(n -> out.append("- ").append(n).append('\n'));
			out.append('\n');
		}
		if (schedule != null) {
			out.append("Schedule: ").append(schedule).append("\n\n");
		}
		out.append("## How it runs\n\n").append(tree);
		return out.toString();
	}

	/** The problems {@link #report} found. */
	List<String> problems() {
		return problems.stream().map(java.util.function.Supplier::get).toList();
	}

	List<String> notes() {
		return notes;
	}

	private void walk(JobInfo job, int depth, Deque<String> stack) {
		reachedJobs.add(job.name());
		stack.push(job.name());
		String type = job.type();
		if ("Groovy".equals(type)) {
			line(depth, "job " + job.name() + " [Groovy]: a script decides what runs (not analysed)");
			opaque = true;
			stack.pop();
			return;
		}
		if ("ExternalJob".equals(type)) {
			String called = job.steps().isEmpty() ? "?" : job.steps().get(0).name();
			line(depth, "job " + job.name() + " [ExternalJob]: runs " + job.externalProject() + "." + called);
			// counted as building every dimension that project's loads build here
			for (Elsewhere e : elsewhere) {
				if (e.project().equalsIgnoreCase(String.valueOf(job.externalProject()))) {
					builtDims.put(key(e.database(), e.dimension()), ++group);
				}
			}
			stack.pop();
			return;
		}
		line(depth, "job " + job.name() + " [" + type + "]" + (job.loopSource() != null ? ": once per row of " + job.loopSource() : ""));
		boolean parallelJob = "Parallel".equals(type) || "LoopParallel".equals(type);
		boolean inGroup = false;
		for (Step s : job.steps()) {
			boolean parallel = parallelJob && s.parallel();
			if (!parallel || !inGroup) {
				group++;
			}
			inGroup = parallel;
			if ("job".equals(s.kind())) {
				JobInfo sub = jobs.get(s.name());
				if (sub == null) {
					line(depth + 1, "job " + s.name() + ": **not in the project**");
					problems.add(() -> "job " + job.name() + " runs " + s.name() + ", which the project doesn't have (or is inactive)");
				} else if (stack.contains(s.name())) {
					line(depth + 1, "job " + s.name() + ": **cycle**");
					String cycle = "cycle: " + String.join(" → ", stack.reversed()) + " → " + s.name();
					problems.add(() -> cycle);
				} else {
					walk(sub, depth + 1, stack);
				}
			} else {
				load(s.name(), depth + 1, parallel);
			}
		}
		Set<String> databases = new java.util.TreeSet<>();
		for (Step s : job.steps()) {
			LoadInfo l = "job".equals(s.kind()) ? null : loads.get(s.name());
			if (l != null && l.database() != null && (l.dimension() || l.cube())) {
				databases.add(l.database());
			}
		}
		if (databases.size() > 1) {
			notes.add("job " + job.name() + " runs loads of several OLAP databases " + databases + ": with several databases, give each its own "
					+ "sub-job under default, with its own dimension and cube jobs below it");
		}
		stack.pop();
	}

	private void load(String name, int depth, boolean parallel) {
		LoadInfo l = loads.get(name);
		if (l == null) {
			line(depth, "load " + name + ": **not in the project**");
			problems.add(() -> "load " + name + " is run but not in the project (or inactive)");
			return;
		}
		boolean first = reachedLoads.add(name);
		String p = parallel ? " (parallel)" : "";
		if (l.dimension()) {
			line(depth, "load " + name + " → dimension " + l.target() + (l.database() != null ? " (" + l.database() + ")" : "") + (l.createMode() ? ", elements mode create" : "") + p);
			if (l.createMode()) {
				for (Map.Entry<String, List<String>> c : loadedCubes.entrySet()) {
					if (c.getKey().startsWith(key(l.database(), "")) && c.getValue().stream().anyMatch(d -> d.equalsIgnoreCase(l.target()))) {
						problems.add(() -> "load " + name + " recreates dimension " + l.target() + " (elements mode create), which deletes the cube "
								+ c.getKey().substring(c.getKey().indexOf('/') + 1) + " loaded before it");
					}
				}
			}
			if (first && lackingCalendar.contains(name)) {
				String text = "load " + name + " asks for a time dimension " + l.target() + " without a calendar: no Calendar extract is among its sources, "
						+ "so the dimension becomes a normal one. Build its elements with a Calendar extract, or take type=\"time\" off";
				problems.add(() -> text);
			}
			write(name, key(l.database(), "dimension " + l.target()));
			builtDims.put(key(l.database(), l.target()), group);
		} else if (l.cube()) {
			line(depth, "load " + name + " → cube " + l.target() + (l.cubeDimensions() != null ? " " + l.cubeDimensions() : "")
					+ (l.database() != null ? " (" + l.database() + ")" : "") + p);
			write(name, key(l.database(), "cube " + l.target()));
			if (l.cubeDimensions() == null) {
				notes.add("cube load " + name + ": its dimensions are unknown here (the cube doesn't exist and cube/dimensions doesn't list them)");
			} else {
				for (String d : l.cubeDimensions()) {
					Integer at = builtDims.get(key(l.database(), d));
					if (at != null && at != group) {
						continue;
					}
					if (at != null) {
						problems.add(() -> "load " + name + " runs in parallel with the load of its dimension " + d);
						continue;
					}
					problems.add(() -> missing(name, l, d));
				}
				loadedCubes.put(key(l.database(), l.target()), l.cubeDimensions());
			}
		} else {
			line(depth, "load " + name + " [" + l.type() + "]" + p);
		}
	}

	/** Why a cube's dimension is not built before its load, and what to do. */
	private String missing(String load, LoadInfo cube, String dim) {
		List<String> own = loads.values().stream().filter(o -> o.dimension() && key(o.database(), o.target()).equals(key(cube.database(), dim)))
				.map(LoadInfo::name).toList();
		if (!own.isEmpty()) {
			boolean ran = own.stream().anyMatch(reachedLoads::contains);
			return "load " + load + " runs before the load of its dimension " + dim + " (" + String.join(", ", own) + (ran ? ", which runs later)"
					: ", which this job doesn't run)") + ": the cube is loaded with the previous elements";
		}
		List<String> other = elsewhere.stream().filter(e -> key(e.database(), e.dimension()).equals(key(cube.database(), dim)))
				.map(e -> e.open() ? e.project() + "." + e.load() : "one you can't open").distinct().toList();
		if (!other.isEmpty()) {
			return "dimension " + dim + " of cube " + cube.target() + " is built by another project (" + String.join(", ", other)
					+ "): call that project's job with an ExternalJob before " + load;
		}
		return "no load builds dimension " + dim + " of cube " + cube.target() + " (built by hand, or missing)";
	}

	private void write(String load, String object) {
		Map<String, String> writes = groupWrites.computeIfAbsent(group, g -> new HashMap<>());
		String other = writes.putIfAbsent(object, load);
		if (other != null && !other.equals(load)) {
			problems.add(() -> "loads " + other + " and " + load + " run in parallel and write the same " + object.substring(object.indexOf('/') + 1));
		}
	}

	private void line(int depth, String text) {
		tree.append("  ".repeat(depth)).append("- ").append(text).append('\n');
	}

	/** {@code ${name}} replaced by the project variable's value where there is one (database names often use them). */
	static String resolve(String text, Map<String, String> variables) {
		if (text == null || !text.contains("${")) {
			return text;
		}
		StringBuilder out = new StringBuilder();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$\\{([^}]+)}").matcher(text);
		while (m.find()) {
			String v = variables.get(m.group(1));
			m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(v != null ? v : m.group()));
		}
		m.appendTail(out);
		return out.toString();
	}

	/** The dimensions of the loads, for the caller to look up which other projects build them. */
	static Set<String> databases(Map<String, LoadInfo> loads) {
		Set<String> dbs = new LinkedHashSet<>();
		loads.values().forEach(l -> {
			if (l.database() != null) {
				dbs.add(l.database());
			}
		});
		return dbs;
	}
}
