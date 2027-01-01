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

package com.proclos.colibriweb.rest.olap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.etl.core.util.DimensionMetadataUtil;

/**
 * What a cube's saved Views say about its data, for the cube profile (plan ai-mcp-integration §7.3, §12): how they
 * format each measure (a currency there is the unit the values have, which nothing else in the cube records), and on
 * which element they slice a dimension they don't show (where a dimension has alternative totals, the one nearly every
 * View uses is the one to query). Counted over the Views the user may open.
 */
final class ViewUsage {

	/** Views counted, and per dimension: element -> number of Views slicing on it. */
	private int views;
	private final Map<String, Map<String, Integer>> slices = new HashMap<>();
	/** Per measure element: format description -> number of Views. */
	private final Map<String, Map<String, Integer>> formats = new HashMap<>();

	/**
	 * Adds a View: its layout XML, its default number format (for measures it doesn't format itself) and its locale
	 * (for the currency symbol).
	 */
	void add(Element layoutXml, String defaultPattern, Locale locale, String measureDimension) {
		ViewLayout layout = ViewLayoutCodec.fromXml(layoutXml);
		views++;
		for (List<AxisDimension> axis : java.util.Arrays.asList(layout.filters, layout.unused)) {
			for (AxisDimension ad : axis == null ? List.<AxisDimension>of() : axis) {
				String slice = slice(ad);
				if (slice != null) {
					slices.computeIfAbsent(ad.dimension, k -> new HashMap<>()).merge(slice, 1, Integer::sum);
				}
			}
		}
		if (measureDimension == null) {
			return;
		}
		for (List<AxisDimension> axis : java.util.Arrays.asList(layout.columns, layout.rows, layout.filters, layout.unused)) {
			for (AxisDimension ad : axis == null ? List.<AxisDimension>of() : axis) {
				if (!measureDimension.equals(ad.dimension) || ad.measureFormats == null) {
					continue;
				}
				for (Map.Entry<String, String> mf : ad.measureFormats.entrySet()) {
					if (mf.getKey() == null || dynamic(mf.getKey())) {
						continue;
					}
					String pattern = mf.getValue() == null || mf.getValue().isBlank() ? defaultPattern : mf.getValue();
					String described = describe(pattern, locale);
					if (described != null) {
						formats.computeIfAbsent(mf.getKey(), k -> new HashMap<>()).merge(described, 1, Integer::sum);
					}
				}
			}
		}
	}

	int views() {
		return views;
	}

	/** How Views format the measure, most frequent first: "€, 2 decimals (213); number, 2 decimals (190)", or null. */
	String formats(String measure) {
		Map<String, Integer> counts = formats.get(measure);
		return counts == null ? null : ranked(counts, 3, java.util.function.Function.identity());
	}

	/** The currency some View shows the measure in ("€"), or null. */
	String currency(String measure) {
		Map<String, Integer> counts = formats.get(measure);
		if (counts == null) {
			return null;
		}
		return counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).map(Map.Entry::getKey)
				.filter(f -> f.contains(", ") && !f.startsWith("number")).map(f -> f.substring(0, f.indexOf(", "))).findFirst().orElse(null);
	}

	/**
	 * The elements Views filter the dimension on, most frequent first: "Balance (317); Gross (21); … of 390
	 * Views", or null.
	 */
	String slices(String dimension, java.util.function.Function<String, String> label) {
		Map<String, Integer> counts = slices.get(dimension);
		if (counts == null) {
			return null;
		}
		return ranked(counts, 3, label) + " of " + counts.values().stream().mapToInt(Integer::intValue).sum() + " Views";
	}

	/** The element most Views slice the dimension on, if at least half of the slicing Views (and three) use it. */
	String dominantSlice(String dimension) {
		Map<String, Integer> counts = slices.get(dimension);
		if (counts == null) {
			return null;
		}
		int all = counts.values().stream().mapToInt(Integer::intValue).sum();
		return counts.entrySet().stream().max(Map.Entry.comparingByValue()).filter(e -> e.getValue() >= 3 && e.getValue() * 2 >= all)
				.map(Map.Entry::getKey).orElse(null);
	}

	/** The element a filter or unused dimension shows: the active one (or the only one), by its own name. */
	static String slice(AxisDimension ad) {
		if (ad.selectedElements == null || ad.selectedElements.isEmpty()) {
			return null;
		}
		SelectedElement chosen = null;
		for (SelectedElement se : ad.selectedElements) {
			if (Boolean.TRUE.equals(se.active)) {
				chosen = se;
				break;
			}
		}
		if (chosen == null && ad.selectedElements.size() == 1) {
			chosen = ad.selectedElements.get(0);
		}
		if (chosen == null || chosen.path == null || chosen.path.isEmpty()) {
			return null;
		}
		String name = chosen.path.get(chosen.path.size() - 1);
		return dynamic(chosen.path.get(0)) || dynamic(name) ? null : name;
	}

	/**
	 * A number format pattern as a model needs it: "€, 2 decimals", "whole number", "number, up to 8 decimals",
	 * "percent". The currency placeholder ¤ is the View's currency.
	 */
	static String describe(String pattern, Locale locale) {
		if (pattern == null || pattern.isBlank()) {
			return null;
		}
		String p = pattern.trim();
		String kind;
		if (p.contains(LocaleUtil.CURRENCYPLACEHOLDER)) {
			kind = LocaleUtil.getInstance().getCurrencySymbol(locale);
		} else if (p.contains("€") || p.contains("$") || p.contains("£")) {
			kind = p.contains("€") ? "€" : p.contains("$") ? "$" : "£";
		} else if (p.contains("%")) {
			return "percent";
		} else {
			kind = null;
		}
		int dot = p.indexOf('.');
		int required = 0;
		int optional = 0;
		if (dot >= 0) {
			for (char ch : p.substring(dot + 1).toCharArray()) {
				if (ch == '0') {
					required++;
				} else if (ch == '#') {
					optional++;
				}
			}
		}
		String digits = required + optional == 0 ? null
				: optional == 0 ? required + (required == 1 ? " decimal" : " decimals") : "up to " + (required + optional) + " decimals";
		if (kind == null) {
			return digits == null ? "whole number" : "number, " + digits;
		}
		return digits == null ? kind + ", whole amounts" : kind + ", " + digits;
	}

	private static boolean dynamic(String name) {
		return name.startsWith(DimensionMetadataUtil.DYNPREFIX) || name.startsWith(DimensionMetadataUtil.SYNPREFIX);
	}

	private static String ranked(Map<String, Integer> counts, int max, java.util.function.Function<String, String> label) {
		List<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
		list.sort(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
		List<String> parts = new ArrayList<>();
		for (Map.Entry<String, Integer> e : list.subList(0, Math.min(max, list.size()))) {
			parts.add(label.apply(e.getKey()) + " (" + e.getValue() + ")");
		}
		if (list.size() > max) {
			parts.add("…");
		}
		return String.join("; ", parts);
	}
}
