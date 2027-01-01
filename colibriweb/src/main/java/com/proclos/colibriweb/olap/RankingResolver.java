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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collections;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.ReadControl;
import com.proclos.joc.core.PathKey;

/**
 * Resolves the ranking elements of a query before it reads (plan {@code olap-abc-analysis.md} §3, §6): per ranking element
 * selected in a dimension (as an entry, or as the filter element) one ordinary cell read of its candidates against the
 * context, the ranking in Java ({@link RankingCalculator}) and the calculated tree in that dimension's forest
 * ({@link DynamicDimension#applyCalculatedTree}). The same on every backend: the read goes through {@link OlapUtil}, so
 * dynamic context elements are virtual elements on fluxolap and the Java pivot elsewhere.
 * <p>
 * The context of the value, per other dimension of the cube: the element the ranking names for it, else the View's filter
 * element when the dimension is a filter, else the dimension's total ({@link TotalRoot}). The filters are resolved first,
 * so a ranking on the rows sees a filter that is itself a ranking ("A customers") as calculated.
 * <p>
 * A result is shared by every query of the server ({@code SHARED}) while database, cube, the ranking, its candidates,
 * its context and the cube's last change are the same; a backend that does not know the last change (legacy Palo) reads
 * every time.
 */
final class RankingResolver {

	private static final Logger log = LogManager.getLogger(RankingResolver.class);

	private final ICube cube;
	private final CellFormat numberFormat;
	private final Locale locale;
	private final ReadControl readControl;

	/**
	 * Results of every query of this server, by {@link #memoKey}: the widgets of a dashboard that share a common filter on a
	 * ranking, a View recalculated after opening an element, users with the same restriction. A result being calculated is
	 * waited for, not calculated again (widgets calculate in parallel). The key holds the cube's last change, so a load
	 * makes new keys; the oldest entries go beyond {@link #SHARED_RESULTS}.
	 */
	private static final int SHARED_RESULTS = 64;
	private static final Map<String, CompletableFuture<List<RankingCalculator.Group>>> SHARED = Collections
			.synchronizedMap(new LinkedHashMap<String, CompletableFuture<List<RankingCalculator.Group>>>(16, 0.75f, true) {
				private static final long serialVersionUID = 1L;

				@Override
				protected boolean removeEldestEntry(Map.Entry<String, CompletableFuture<List<RankingCalculator.Group>>> eldest) {
					return size() > SHARED_RESULTS;
				}
			});

	RankingResolver(ICube cube, CellFormat numberFormat, Locale locale, ReadControl readControl) {
		this.cube = cube;
		this.numberFormat = numberFormat;
		this.locale = locale;
		this.readControl = readControl;
	}

	/**
	 * Whether any dimension had a ranking element (its selection may have changed). The filters one after the other: a
	 * filter ranking may be another one's context. Then the rows and columns, one dimension per thread when several have
	 * rankings: their contexts are the filters and the totals of the other axes, not each other. Virtual threads, not
	 * etlcore's CPU pool: a dashboard's widgets run there, and waiting in it for more of it could starve it.
	 */
	boolean resolve(List<DynamicDimension> filters, List<DynamicDimension> rows, List<DynamicDimension> columns) {
		List<DynamicDimension> all = new ArrayList<>(filters);
		all.addAll(rows);
		all.addAll(columns);
		boolean any = false;
		for (DynamicDimension d : filters) {
			for (String name : rankingsOf(d)) {
				resolve(d, name, all, filters);
				any = true;
			}
		}
		Map<DynamicDimension, Set<String>> axes = new LinkedHashMap<>();
		for (DynamicDimension d : all.subList(filters.size(), all.size())) {
			Set<String> names = rankingsOf(d);
			if (!names.isEmpty()) {
				axes.put(d, names);
			}
		}
		if (axes.size() == 1) {
			Map.Entry<DynamicDimension, Set<String>> only = axes.entrySet().iterator().next();
			only.getValue().forEach(name -> resolve(only.getKey(), name, all, filters));
		} else if (axes.size() > 1) {
			try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
				List<Future<?>> futures = new ArrayList<>();
				for (Map.Entry<DynamicDimension, Set<String>> axis : axes.entrySet()) {
					futures.add(threads.submit(() -> axis.getValue().forEach(name -> resolve(axis.getKey(), name, all, filters))));
				}
				for (Future<?> f : futures) {
					join(f);
				}
			}
		}
		return any || !axes.isEmpty();
	}

	/** Waits for a ranking of another thread; its failure (a configuration problem, a stopped read) is this query's. */
	private static void join(Future<?> future) {
		try {
			future.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while ranking", e);
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException r) {
				throw r;
			}
			throw new IllegalStateException(e.getCause());
		}
	}

	/** The ranking elements the dimension's selection uses: the first name of its entries' paths and of its filter element. */
	static Set<String> rankingsOf(DynamicDimension d) {
		Set<String> names = new LinkedHashSet<>();
		DynamicForrest forest = d.getDynamicForrest();
		if (forest == null) {
			return names;
		}
		List<ElementWrapper> wrappers = new ArrayList<>(d.getSelectionHandler().getSelectedElementObjects());
		wrappers.add(d.getSelectionHandler().getSelectedFilterElement());
		Set<String> checked = new java.util.HashSet<>(); // a View may select hundreds of thousands of entries under few roots
		for (ElementWrapper w : wrappers) {
			if (w != null && w.getElement() != null) {
				String[] parents = w.getParentPath();
				String root = parents != null && parents.length > 0 ? parents[0] : w.getElement().getName();
				if (checked.add(root) && forest.isRanking(root)) {
					names.add(root);
				}
			}
		}
		return names;
	}

	private void resolve(DynamicDimension d, String name, List<DynamicDimension> all, List<DynamicDimension> filters) {
		ITreeManager definitionTree = d.getDynamicForrest().getDefinitionTree(name);
		IElement root = definitionTree.getElementByName(name);
		for (ElementWrapper w : d.getSelectionHandler().getSelectedElementObjects()) {
			if (w.getElement() != null && ElementType.ELEMENT_DYNAMIC_TIME_COMPARISON.equals(w.getElement().getType())) {
				// decided 2026-11-25: not combined at first (the comparison reads per reference element, the ranking once)
				throw new IllegalArgumentException("Ranking " + RankingTrees.displayName(name) + " cannot be combined with the time comparison "
						+ ElementLabel.unmarked(w.getElement().getName()) + " in dimension " + d.getName());
			}
		}
		RankingDefinition definition = RankingDefinition.parse(root.getScript());
		String problem = definition.problem();
		if (problem != null) {
			throw new IllegalArgumentException("Ranking " + RankingTrees.displayName(name) + ": " + problem);
		}
		Timing t = new Timing();
		List<IElement> candidates = candidates(d, definition, name);
		t.lap("candidates");
		Map<DynamicDimension, ElementWrapper> context = context(d, definition, all, filters, name);
		String key = memoKey(name, definition, candidates, context);
		t.lap("context");
		List<RankingCalculator.Group> groups = null;
		CompletableFuture<List<RankingCalculator.Group>> mine = null;
		if (key != null) {
			CompletableFuture<List<RankingCalculator.Group>> pending = new CompletableFuture<>();
			CompletableFuture<List<RankingCalculator.Group>> existing = SHARED.putIfAbsent(key, pending);
			if (existing == null) {
				mine = pending;
			} else {
				try {
					groups = existing.join(); // calculated, or being calculated by another query
				} catch (RuntimeException e) {
					// that query failed or was stopped: this one calculates for itself
				}
			}
		}
		boolean kept = groups != null;
		if (groups == null) {
			try {
				Map<String, Double> values = read(d, candidates, context, t);
				List<RankingCalculator.Candidate> ranked = new ArrayList<>(candidates.size());
				for (IElement c : candidates) {
					ranked.add(new RankingCalculator.Candidate(c.getName(), values.get(c.getName())));
				}
				groups = RankingCalculator.rank(definition, ranked);
				t.lap("rank");
				if (mine != null) {
					mine.complete(groups);
				}
			} catch (RuntimeException | Error e) { // also when memory runs out: the others wait for this result
				if (mine != null) {
					SHARED.remove(key, mine);
					mine.completeExceptionally(e);
				}
				throw e;
			}
		} else {
			t.lap("shared result");
		}
		ITreeManager tree = RankingTrees.calculated(definitionTree, groups, d.getDimension(), d.getDynamicForrest().getIdGenerator());
		t.lap("tree");
		d.applyCalculatedTree(name, tree);
		t.lap("selection");
		String message = "Ranking " + name + " of dimension " + d.getName() + ": " + candidates.size() + " candidates" + (kept ? ", result kept" : "")
				+ ", " + t;
		if (t.total() > 1000) {
			log.info(message);
		} else {
			log.debug(message);
		}
	}

	/** The phases of one ranking in milliseconds, for the log line. */
	static final class Timing {
		private final long start = System.nanoTime();
		private long last = start;
		private final StringBuilder phases = new StringBuilder();

		void lap(String phase) {
			long now = System.nanoTime();
			phases.append(phases.length() == 0 ? "" : ", ").append(phase).append(' ').append((now - last) / 1_000_000).append(" ms");
			last = now;
		}

		long total() {
			return (last - start) / 1_000_000;
		}

		@Override
		public String toString() {
			return total() + " ms (" + phases + ")";
		}
	}

	/**
	 * The candidates: the leaves (or children) of the base in the dimension as the user may see it, all its leaves without a
	 * base; the base may be an element or a dynamic element of the dimension. String elements are left out.
	 */
	static List<IElement> candidates(DynamicDimension d, RankingDefinition definition, String name) {
		IDimension dimension = d.getDimension();
		Set<IElement> result = new LinkedHashSet<>();
		if (definition.getBase() == null) {
			for (IElement e : dimension.getElementsSet()) {
				if (e.getChildCount() == 0) {
					add(dimension, e, result);
				}
			}
			return new ArrayList<>(result);
		}
		IElement base = d.getElementByName(definition.getBase());
		if (base == null || definition.getBase().equals(name)) {
			throw new IllegalArgumentException("Ranking " + RankingTrees.displayName(name) + ": the base " + definition.getBase()
					+ " is not an element of dimension " + d.getName());
		}
		if (definition.getMembers() == RankingDefinition.Members.CHILDREN) {
			for (IElement c : base.getChildren()) {
				add(dimension, c, result);
			}
		} else {
			collectLeaves(dimension, base, result, new java.util.HashSet<>());
		}
		return new ArrayList<>(result);
	}

	private static void collectLeaves(IDimension dimension, IElement element, Set<IElement> result, Set<IElement> seen) {
		if (!seen.add(element)) {
			return;
		}
		if (element.getChildCount() == 0) {
			add(dimension, element, result);
			return;
		}
		for (IElement c : element.getChildren()) {
			collectLeaves(dimension, c, result, seen);
		}
	}

	/** The dimension's own element of the name (a dynamic tree's copy is not a candidate), unless dynamic or a string. */
	private static void add(IDimension dimension, IElement element, Set<IElement> result) {
		IElement own = dimension.getElementByName(element.getName());
		if (own != null && (own.getType() == null || (!own.getType().isDynamic() && own.getType() != ElementType.ELEMENT_STRING))) {
			result.add(own);
		}
	}

	/** Per other dimension of the query the element the value is read at (§4). */
	private static Map<DynamicDimension, ElementWrapper> context(DynamicDimension ranked, RankingDefinition definition, List<DynamicDimension> all,
			List<DynamicDimension> filters, String name) {
		Map<DynamicDimension, ElementWrapper> context = new LinkedHashMap<>();
		for (String dimension : definition.getValues().keySet()) {
			if (all.stream().noneMatch(d -> d.getName().equals(dimension))) {
				throw new IllegalArgumentException("Ranking " + RankingTrees.displayName(name) + ": the cube has no dimension " + dimension);
			}
		}
		for (DynamicDimension d : all) {
			if (d == ranked) {
				continue;
			}
			String fixed = definition.getValues().get(d.getName());
			ElementWrapper w;
			if (fixed != null) {
				IElement e = d.getElementByName(fixed);
				if (e == null) {
					throw new IllegalArgumentException("Ranking " + RankingTrees.displayName(name) + ": no element " + fixed + " in dimension " + d.getName());
				}
				w = new ElementWrapper(e, new String[0]);
			} else if (filters.contains(d) && d.getSelectionHandler().getSelectedFilterElement() != null) {
				w = new ElementWrapper(d.getSelectionHandler().getSelectedFilterElement());
			} else {
				IElement total = TotalRoot.find(d.getDimension());
				if (total == null) {
					IElement[] roots = TotalRoot.rootsTotalFirst(d.getDimension());
					total = roots.length > 0 ? roots[0] : null;
				}
				if (total == null) {
					throw new IllegalArgumentException("Ranking " + RankingTrees.displayName(name) + ": dimension " + d.getName() + " has no element");
				}
				w = new ElementWrapper(total, new String[0]);
			}
			w.setPaloElementId(null);
			w.setSubstitueCalc(null);
			context.put(d, w);
		}
		return context;
	}

	/** The key of a result, or null when the cube does not know its last change (the result is not kept). */
	private String memoKey(String name, RankingDefinition definition, List<IElement> candidates, Map<DynamicDimension, ElementWrapper> context) {
		Instant modified;
		try {
			modified = cube.getLastModified();
		} catch (Exception e) {
			modified = null;
		}
		if (modified == null) {
			return null;
		}
		// shared by every query of the server: the database and cube, and digests, not 32-bit hashes, of what differs
		String database = cube.getDatabase() != null ? cube.getDatabase().getName() : "";
		StringBuilder key = new StringBuilder(database).append('\u0001').append(cube.getName()).append('\u0001').append(modified).append('\u0001')
				.append(name).append('\u0001').append(definition.toXml());
		for (Map.Entry<DynamicDimension, ElementWrapper> c : context.entrySet()) {
			key.append('\u0001').append(c.getKey().getName()).append('=').append(c.getValue().getStringPath());
			if (c.getValue().isArteficial()) {
				MessageDigest digest = sha256();
				content(c.getValue().getElement(), digest); // a context ranking's members are part of the context
				key.append('#').append(HexFormat.of().formatHex(digest.digest()));
			}
		}
		MessageDigest digest = sha256(); // the candidates: the dimension as the user may see it
		for (IElement e : candidates) {
			digest.update(e.getName().getBytes(StandardCharsets.UTF_8));
			digest.update((byte) 0);
		}
		key.append('\u0001').append(candidates.size()).append(':').append(HexFormat.of().formatHex(digest.digest()));
		return key.toString();
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** What a dynamic element consolidates: its descendants' names and weights in order. */
	private static void content(IElement element, MessageDigest digest) {
		for (IElement c : element.getChildren()) {
			Double weight = c.getWeight(element);
			digest.update(c.getName().getBytes(StandardCharsets.UTF_8));
			digest.update((byte) 0);
			digest.update(String.valueOf(weight).getBytes(StandardCharsets.UTF_8));
			digest.update((byte) 1);
			content(c, digest);
			digest.update((byte) 2);
		}
	}

	/** The candidates' values: one read of the candidates on the rows against one element per other dimension. */
	private Map<String, Double> read(DynamicDimension ranked, List<IElement> candidates, Map<DynamicDimension, ElementWrapper> context, Timing t) {
		Map<String, Double> values = new HashMap<>();
		if (candidates.isEmpty()) {
			return values;
		}
		DynamicDimension rows = new DynamicDimension(ranked);
		List<ElementWrapper> candidateWrappers = new ArrayList<>(candidates.size());
		for (IElement c : candidates) {
			candidateWrappers.add(new ElementWrapper(c, new String[0]));
		}
		rows.getSelectionHandler().getSelectedElementObjects().addAll(candidateWrappers);
		List<DynamicDimension> filters = new ArrayList<>();
		for (Map.Entry<DynamicDimension, ElementWrapper> c : context.entrySet()) {
			DynamicDimension f = new DynamicDimension(c.getKey());
			f.getSelectionHandler().getSelectedElementObjects().add(c.getValue());
			f.getSelectionHandler().setSelectedFilterElement(c.getValue());
			filters.add(f);
		}
		OlapUtil query = new OlapUtil(cube, filters, List.of(), List.of(rows), numberFormat, locale, ZeroSupMode.NONE);
		query.setRankings(false); // the context is resolved already
		query.setReadControl(readControl);
		t.lap("read setup");
		CellsUtil cells = query.queryCells();
		t.lap("read");
		IDimension[] cubeDimensions = cube.getDimensions();
		Map<String, Integer> position = new HashMap<>();
		for (int i = 0; i < cubeDimensions.length; i++) {
			position.put(cubeDimensions[i].getName(), i);
		}
		int[] base = new int[cubeDimensions.length];
		for (DynamicDimension f : filters) {
			Long id = f.getSelectionHandler().getSelectedFilterElement().getPaloElementId();
			Integer at = position.get(f.getName());
			if (id == null || at == null) {
				return values; // not in the cube: nothing to rank by
			}
			base[at] = id.intValue();
		}
		Integer rankedPosition = position.get(ranked.getName());
		if (rankedPosition == null) {
			return values;
		}
		for (ElementWrapper w : candidateWrappers) {
			if (w.getPaloElementId() == null) {
				continue;
			}
			int[] ids = base.clone();
			ids[rankedPosition] = w.getPaloElementId().intValue();
			Double value = cells.getNumericValue(new PathKey(ids));
			if (value != null) {
				values.put(w.getElement().getName(), value);
			}
		}
		t.lap("values");
		return values;
	}
}
