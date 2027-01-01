package com.proclos.colibriweb.system;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Who may do what, read from the sources: the path policies of the configuration (the doors), and every REST endpoint, MCP tool
 * and page with its door and the checks its code makes. {@link AccessTableTest} compares it with the stored table, so that a new
 * endpoint, or one whose check changed, is noticed. It names the checks that are there; that they are the right ones is for
 * whoever changes the stored table to decide.
 */
public final class AccessTable {

	private static final Pattern ENDPOINT = Pattern.compile("@(GET|POST|PUT|PATCH|DELETE)\\b");
	private static final Pattern TOOL = Pattern.compile("@(Tool|ResourceTemplate|Resource|Prompt)\\(\\s*(?:name\\s*=\\s*)\"([^\"]+)\"");
	private static final Pattern PATH = Pattern.compile("@Path\\(\"([^\"]*)\"\\)");
	private static final Pattern CLASS = Pattern.compile("\\b(?:class|interface)\\s+\\w+");
	/** A method declaration: one level of indentation, package-private ones included. */
	private static final Pattern METHOD = Pattern.compile("(?m)^(?:\\t| {4})(?:(?:public|protected|private|static|final|abstract|synchronized|default) +)*"
			+ "(?:<[^(\\n]*?> +)?[\\w<>\\[\\], .?]+? +(\\w+) *\\(");
	private static final Pattern EXTENDS = Pattern.compile("\\bclass\\s+\\w+(?:<[^{]*?>)?\\s+extends\\s+(\\w+)");
	private static final Pattern NAMED = Pattern.compile("@Named\\(\"(\\w+)\"\\)");
	private static final Pattern PAGE_ACTION = Pattern.compile("action=\"#\\{(\\w+)\\.takeScope\\(\\)\\}\"");
	private static final Pattern NAVIGATION = Pattern.compile("checkNavigation\\(.*Security\\.(\\w+)\\)");
	/** The checks by name, as the support classes of the APIs and of MCP offer them. */
	private static final Pattern CHECK = Pattern.compile("\\b(requirePermission|requireCreate|requireReadable|requireEditable|requireDeletable|requireOlapRead|"
			+ "requirePlanner|requireEtlAdmin|requireEnabled|requireForVariables|hasPermission|canRead|readable|hasAccess|etlUser|kjubUser|kjubWriter|"
			+ "readableConnections|lookup\\(\\)\\s*\\.\\s*(?:connections?|views?|dashboards?)|(?:support|mcp)\\s*\\.\\s*(?:connection|project|component|currentUser))\\s*\\(");
	private static final Pattern CALL = Pattern.compile("(?<![\\w.])(?:this\\.)?(\\w+)\\s*\\(");
	/** Statements that look like calls ({@code if (x) {}}): not methods, or a block such as {@code if (created) { requireCreate(); }} counts as one that every endpoint with an {@code if} calls. */
	private static final Set<String> KEYWORDS = Set.of("if", "for", "while", "switch", "catch", "synchronized", "return", "try", "new", "throw");

	private AccessTable() {
	}

	/** The rows of the endpoints, tools and pages below a source root ({@code src/main}), sorted. */
	public static List<String> rows(Path java, Path pages, List<Path> configurations) throws IOException {
		Map<String, Path> classes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (Path root : new LinkedHashSet<>(List.of(Path.of("src/main/java"), java))) {
			for (Path f : files(root, ".java")) {
				classes.put(f.getFileName().toString().replace(".java", ""), f);
				Matcher named = NAMED.matcher(Files.readString(f));
				if (named.find()) {
					classes.put(named.group(1), f);
				}
			}
		}
		Doors doors = new Doors(configurations);
		Set<String> rows = new TreeSet<>(new Doors(configurations.subList(configurations.size() - 1, configurations.size())).rows());
		for (Path f : files(java, ".java")) {
			Source source = new Source(Files.readString(f));
			source.endpoints(f.getFileName().toString().replace(".java", ""), doors, rows);
		}
		for (Path f : files(pages, ".xhtml")) {
			String path = "/" + pages.relativize(f).toString().replace('\\', '/');
			if (!FragmentAccessFilter.isFragment(path)) {
				rows.add("PAGE " + path + " | " + pageCheck(Files.readString(f), classes));
			}
		}
		return new ArrayList<>(rows);
	}

	private static List<Path> files(Path root, String extension) throws IOException {
		try (Stream<Path> s = Files.walk(root)) {
			return s.filter(p -> p.toString().endsWith(extension)).sorted().toList();
		}
	}

	private static String pageCheck(String page, Map<String, Path> classes) throws IOException {
		Matcher m = PAGE_ACTION.matcher(page);
		if (!m.find()) {
			return "no check";
		}
		String bean = m.group(1);
		String cls = bean;
		while (cls != null && classes.containsKey(cls)) {
			String source = Files.readString(classes.get(cls));
			int at = source.indexOf("void takeScope()");
			if (at >= 0) {
				Matcher n = NAVIGATION.matcher(source.substring(at, source.indexOf('}', at)));
				return bean + " " + (n.find() ? n.group(1) : "no check");
			}
			Matcher e = EXTENDS.matcher(source);
			cls = e.find() ? e.group(1) : null;
		}
		return bean + " not found";
	}

	/** One Java source: {@code code} is the text with strings and comments blanked, position by position. */
	private static final class Source {
		private final String text;
		private final String code;
		private final Map<String, List<String>> bodies = new TreeMap<>();

		Source(String text) {
			this.text = text;
			this.code = blank(text);
			Matcher m = METHOD.matcher(code);
			while (m.find()) {
				int open = bodyStart(m.end() - 1);
				if (open >= 0) {
					bodies.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(body(open));
				}
			}
		}

		void endpoints(String cls, Doors doors, Collection<String> rows) {
			Matcher c = CLASS.matcher(code);
			int classAt = c.find() ? c.start() : 0;
			Matcher base = PATH.matcher(text);
			String root = base.find() && base.start() < classAt ? base.group(1) : "";
			Matcher e = ENDPOINT.matcher(code);
			while (!root.isEmpty() && e.find()) { // a base class has no path of its own
				Matcher m = METHOD.matcher(code);
				if (!m.find(e.end())) {
					continue;
				}
				Matcher p = PATH.matcher(text.substring(e.end(), m.start()));
				String path = join(root, p.find() ? p.group(1) : "");
				rows.add(e.group(1) + " " + path + " | " + doors.of(path, e.group(1)) + " | " + checks(m) + " | " + cls + "." + m.group(1));
			}
			Matcher t = TOOL.matcher(text);
			while (t.find()) {
				Matcher m = METHOD.matcher(code);
				if (code.charAt(t.start()) == '@' && m.find(t.end())) {
					rows.add("MCP " + t.group(1).toLowerCase(Locale.ROOT) + " " + t.group(2) + " | " + checks(m) + " | " + cls + "." + m.group(1));
				}
			}
		}

		/** The checks in the method's body and in the methods of the same class it calls, in their order. */
		private String checks(Matcher method) {
			Set<String> found = new LinkedHashSet<>();
			int open = bodyStart(method.end() - 1);
			if (open >= 0) {
				collect(body(open), found, new LinkedHashSet<>(Set.of(method.group(1))));
			}
			return found.isEmpty() ? "no check" : String.join(", ", found);
		}

		private void collect(String body, Set<String> found, Set<String> seen) {
			Matcher m = Pattern.compile(CHECK.pattern() + "|" + CALL.pattern()).matcher(body);
			while (m.find()) {
				if (m.group(1) != null) {
					String arguments = body.substring(m.end(), closing(body, m.end() - 1));
					Matcher action = Pattern.compile("Security\\.(\\w+)").matcher(arguments);
					Matcher type = Pattern.compile("^\\s*(\\w+)\\.class").matcher(arguments);
					Set<String> detail = new LinkedHashSet<>();
					while (action.find()) {
						detail.add(action.group(1));
					}
					if (type.find()) {
						detail.add(type.group(1));
					}
					found.add(m.group(1).replaceAll("\\s", "") + (detail.isEmpty() ? "" : "(" + String.join("/", detail) + ")"));
				} else if (!KEYWORDS.contains(m.group(2)) && bodies.containsKey(m.group(2)) && seen.add(m.group(2))) {
					for (String b : bodies.get(m.group(2))) {
						collect(b, found, seen);
					}
				}
			}
		}

		/** The opening brace of the method whose parameter list opens at {@code parenthesis}; -1 without a body. */
		private int bodyStart(int parenthesis) {
			int end = closing(code, parenthesis);
			int brace = code.indexOf('{', end);
			int semicolon = code.indexOf(';', end);
			return brace < 0 || semicolon >= 0 && semicolon < brace ? -1 : brace;
		}

		private String body(int open) {
			return code.substring(open, Math.min(code.length(), closing(code, open) + 1));
		}

		/** The position of the bracket closing the one at {@code open}. */
		private static int closing(String code, int open) {
			char o = code.charAt(open);
			char c = o == '(' ? ')' : '}';
			int depth = 0;
			for (int i = open; i < code.length(); i++) {
				if (code.charAt(i) == o) {
					depth++;
				} else if (code.charAt(i) == c && --depth == 0) {
					return i;
				}
			}
			return code.length();
		}

		private static String join(String root, String path) {
			String p = path.startsWith("/") ? path : "/" + path;
			return path.isEmpty() || "/".equals(path) ? root : root + p;
		}

		private static String blank(String s) {
			StringBuilder out = new StringBuilder(s);
			Matcher m = Pattern.compile("\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|//[^\\n]*|/\\*[\\s\\S]*?\\*/").matcher(s);
			while (m.find()) {
				for (int i = m.start(); i < m.end(); i++) {
					if (s.charAt(i) != '\n') {
						out.setCharAt(i, ' ');
					}
				}
			}
			return out.toString();
		}
	}

	/** The path policies of the configuration: the most specific path wins, as in Quarkus. */
	private static final class Doors {
		private static final String PERMISSION = "quarkus.http.auth.permission.";
		private final Properties properties = new Properties();

		Doors(List<Path> configurations) throws IOException {
			for (Path f : configurations) {
				try (Reader r = Files.newBufferedReader(f)) {
					properties.load(r);
				}
			}
		}

		/** The path policies themselves: they decide for what no endpoint here names (metrics, the documentation, static files). */
		List<String> rows() {
			List<String> rows = new ArrayList<>();
			for (String key : properties.stringPropertyNames()) {
				if (key.startsWith(PERMISSION) && key.endsWith(".paths")) {
					String name = key.substring(0, key.length() - ".paths".length());
					String policy = properties.getProperty(name + ".policy");
					rows.add("DOOR " + properties.getProperty(key) + " " + properties.getProperty(name + ".methods", "all methods") + " | "
							+ properties.getProperty("quarkus.http.auth.policy." + policy + ".roles-allowed", policy));
				}
			}
			return rows;
		}

		String of(String path, String method) {
			int best = -1;
			Set<String> doors = new TreeSet<>();
			for (String key : properties.stringPropertyNames()) {
				if (!key.startsWith(PERMISSION) || !key.endsWith(".paths")) {
					continue;
				}
				String name = key.substring(PERMISSION.length(), key.length() - ".paths".length());
				for (String pattern : properties.getProperty(key).split(",")) {
					int length = match(pattern.trim(), path);
					if (length < 0 || length < best) {
						continue;
					}
					if (length > best) {
						doors.clear();
						best = length;
					}
					String methods = properties.getProperty(PERMISSION + name + ".methods");
					if (methods == null || List.of(methods.split("\\s*,\\s*")).contains(method)) {
						String policy = properties.getProperty(PERMISSION + name + ".policy");
						doors.add(properties.getProperty("quarkus.http.auth.policy." + policy + ".roles-allowed", policy));
					}
				}
			}
			return doors.isEmpty() ? "denied" : String.join(" and ", doors);
		}

		/** The length of the pattern's fixed part when it matches (an exact match counts one more), else -1. */
		private static int match(String pattern, String path) {
			if (!pattern.endsWith("*")) {
				return pattern.equals(path) ? path.length() + 1 : -1;
			}
			String prefix = pattern.substring(0, pattern.length() - 1);
			String folder = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
			return path.startsWith(prefix) || path.equals(folder) ? folder.length() : -1;
		}
	}
}
