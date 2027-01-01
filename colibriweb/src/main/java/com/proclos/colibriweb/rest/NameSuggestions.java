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

package com.proclos.colibriweb.rest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The names closest to one that was not found, for a "did you mean …?" in an API's 404: an AI model that mistyped a
 * name (lost a {@code *} to Markdown, changed the case, dropped a blank) corrects itself from the answer instead of
 * asking back. Only names the caller may see are passed in.
 */
public final class NameSuggestions {

	private NameSuggestions() {
	}

	/** At most {@code max} names closest to {@code wanted}, best first; names that are not close are left out. */
	public static List<String> closest(String wanted, Collection<String> names, int max) {
		if (wanted == null || wanted.isBlank()) {
			return List.of();
		}
		String w = normalize(wanted);
		record Scored(String name, int score) {
		}
		List<Scored> scored = new ArrayList<>();
		for (String name : names) {
			if (name == null || name.equals(wanted)) {
				continue;
			}
			String n = normalize(name);
			int score;
			if (n.equals(w)) {
				score = 0; // the same but for case, blanks and punctuation
			} else if (w.length() >= 3 && n.length() >= 3 && (n.contains(w) || w.contains(n))) {
				score = 1 + Math.abs(n.length() - w.length());
			} else {
				int d = distance(w, n);
				if (d > Math.max(1, Math.min(w.length(), n.length()) / 3)) {
					continue;
				}
				score = 100 + d;
			}
			scored.add(new Scored(name, score));
		}
		return scored.stream().sorted(Comparator.comparingInt(Scored::score).thenComparing(Scored::name)).limit(max).map(Scored::name).toList();
	}

	/** "; did you mean A, B or C?" for the closest names, or "" when none is close. */
	public static String didYouMean(String wanted, Collection<String> names) {
		List<String> closest = closest(wanted, names, 3);
		if (closest.isEmpty()) {
			return "";
		}
		String list = closest.size() == 1 ? closest.get(0)
				: String.join(", ", closest.subList(0, closest.size() - 1)) + " or " + closest.get(closest.size() - 1);
		return "; did you mean " + list + "?";
	}

	/** Lower case, letters and digits only. */
	static String normalize(String s) {
		StringBuilder b = new StringBuilder(s.length());
		for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) {
			if (Character.isLetterOrDigit(c)) {
				b.append(c);
			}
		}
		return b.toString();
	}

	/** Levenshtein distance. */
	static int distance(String a, String b) {
		int[] previous = new int[b.length() + 1];
		int[] current = new int[b.length() + 1];
		for (int j = 0; j <= b.length(); j++) {
			previous[j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			current[0] = i;
			for (int j = 1; j <= b.length(); j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
			}
			int[] t = previous;
			previous = current;
			current = t;
		}
		return previous[b.length()];
	}
}
