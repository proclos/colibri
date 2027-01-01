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

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.proclos.etl.core.source.filter.RegexEvaluator;

/**
 * A dashboard's group resolver (its "stakeholder filter"): a regular expression on portal group names, searched anywhere in
 * the name and ignoring case, as {@code PortalAccess.hasGroupAccess} and {@code Security.hasGroupAccess} apply it. The
 * dashboard editor shows which groups it matches and refuses to save one that is broken (security audit F5).
 */
public final class PortalGroupResolver {

	/** The resolver for all groups. */
	public static final String ALL = ".";

	private PortalGroupResolver() {
	}

	/**
	 * Why {@code resolver} must not be saved, or null when it is fine (also when blank: no resolver). Refused: an invalid
	 * expression (the portal would fail on it) and one that matches the empty name, which matches every group whatever else it
	 * says: an empty alternative ({@code |} at the start or end, {@code ||}) or a part that may be empty ({@code x*}).
	 */
	public static String problem(String resolver) {
		if (resolver == null || resolver.isBlank() || ALL.equals(resolver.trim())) {
			return null;
		}
		try {
			if (Pattern.compile(resolver, Pattern.CASE_INSENSITIVE).matcher("").find()) {
				return "It matches every group: it has an empty alternative (a '|' at the start or the end, or '||') or a part that may be"
						+ " empty. For all groups write '" + ALL + "'.";
			}
		} catch (PatternSyntaxException e) {
			return "It is not a valid regular expression: " + e.getDescription() + (e.getIndex() >= 0 ? " at position " + (e.getIndex() + 1) : "") + ".";
		}
		return null;
	}

	/** The names among {@code groupNames} that {@code resolver} matches, in the given order; none for a blank or invalid one. */
	public static List<String> matches(String resolver, Collection<String> groupNames) {
		if (resolver == null || resolver.isBlank()) {
			return List.of();
		}
		RegexEvaluator evaluator;
		try {
			evaluator = new RegexEvaluator(resolver, true);
		} catch (PatternSyntaxException e) {
			return List.of();
		}
		return groupNames.stream().filter(evaluator::evaluate).toList();
	}
}
