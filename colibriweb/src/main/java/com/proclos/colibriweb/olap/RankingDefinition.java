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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.etl.core.util.XMLUtil;

/**
 * The configuration of a dynamic element of type {@code RANKING} (plan {@code olap-abc-analysis.md}), stored as XML in the
 * element's script:
 *
 * <pre>
 * &lt;ranking method="abc" order="top" base="Alle Kunden" members="leaves" thresholds="80,95" classes="A,B,C"&gt;
 *   &lt;value dimension="Kennzahl" element="Umsatz"/&gt;
 * &lt;/ranking&gt;
 * </pre>
 *
 * The candidates are the leaves (or children) of {@link #getBase()} in the ranked dimension, all its leaves without a base.
 * Each candidate's value is the cell of the candidate and, per other dimension of the cube, the element {@link #getValues()}
 * names, else the View's filter element, else the dimension's total ({@link RankingResolver}).
 */
public final class RankingDefinition {

	public enum Method {
		/** Classes by cumulative share: an element belongs to the first class whose threshold its share starts below. */
		ABC,
		/** The first {@link RankingDefinition#getCount()} elements. */
		TOP,
		/** The elements whose cumulative share starts below {@link RankingDefinition#getShare()} percent. */
		SHARE,
		/** The elements whose value meets {@link RankingDefinition#getCondition()}. */
		CONDITION;
	}

	public enum Members {
		/** The leaves below the base. */
		LEAVES,
		/** The base's children. */
		CHILDREN;
	}

	public static final String ROOT = "ranking";

	private Method method = Method.ABC;
	private boolean bottom = false;
	private String base;
	private Members members = Members.LEAVES;
	private int count = 10;
	private double share = 80;
	private List<Double> thresholds = new ArrayList<>(List.of(80.0, 95.0));
	private List<String> classes = new ArrayList<>(List.of("A", "B", "C"));
	private String rest;
	private String condition;
	private Map<String, String> values = new LinkedHashMap<>();

	/** Whether the script is a ranking's configuration (cheap: called for the root of every dynamic tree a View selects). */
	public static boolean isRanking(String script) {
		return script != null && script.stripLeading().startsWith("<" + ROOT);
	}

	/** The configuration of the script; an empty script gives the defaults. */
	public static RankingDefinition parse(String script) {
		RankingDefinition d = new RankingDefinition();
		if (script == null || script.isBlank()) {
			return d;
		}
		Element root;
		try {
			root = XMLUtil.stringTojdom(script);
		} catch (Exception e) {
			throw new IllegalArgumentException("The ranking's configuration is not readable: " + e.getMessage(), e);
		}
		if (!ROOT.equals(root.getName())) {
			throw new IllegalArgumentException("The ranking's configuration does not start with <" + ROOT + ">");
		}
		d.method = enumOf(Method.class, root.getAttributeValue("method"), Method.ABC);
		d.bottom = "bottom".equalsIgnoreCase(root.getAttributeValue("order"));
		d.base = blankToNull(root.getAttributeValue("base"));
		d.members = enumOf(Members.class, root.getAttributeValue("members"), Members.LEAVES);
		d.count = intOf(root.getAttributeValue("count"), 10);
		d.share = doubleOf(root.getAttributeValue("share"), 80);
		String thresholds = root.getAttributeValue("thresholds");
		if (thresholds != null && !thresholds.isBlank()) {
			d.thresholds = new ArrayList<>();
			for (String t : thresholds.split("[,;\\s]+")) { // separated by commas; decimals with a point (80.5)
				if (!t.isBlank()) {
					d.thresholds.add(Double.parseDouble(t.trim()));
				}
			}
		}
		String classes = root.getAttributeValue("classes");
		if (classes != null && !classes.isBlank()) {
			d.classes = new ArrayList<>(Arrays.stream(classes.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
		}
		d.rest = blankToNull(root.getAttributeValue("rest"));
		d.condition = blankToNull(root.getAttributeValue("condition"));
		for (Element v : root.getChildren("value")) {
			String dimension = blankToNull(v.getAttributeValue("dimension"));
			String element = blankToNull(v.getAttributeValue("element"));
			if (dimension != null && element != null) {
				d.values.put(dimension, element);
			}
		}
		return d;
	}

	/** The XML of the configuration, with only the attributes its method uses. */
	public String toXml() {
		Element root = new Element(ROOT);
		root.setAttribute("method", method.name().toLowerCase(Locale.ROOT));
		if (method != Method.ABC) {
			root.setAttribute("order", bottom ? "bottom" : "top");
		}
		if (base != null) {
			root.setAttribute("base", base);
		}
		root.setAttribute("members", members.name().toLowerCase(Locale.ROOT));
		switch (method) {
			case ABC:
				root.setAttribute("thresholds", String.join(",", thresholds.stream().map(RankingDefinition::number).toList()));
				root.setAttribute("classes", String.join(",", classes));
				break;
			case TOP:
				root.setAttribute("count", String.valueOf(count));
				break;
			case SHARE:
				root.setAttribute("share", number(share));
				break;
			case CONDITION:
				if (condition != null) {
					root.setAttribute("condition", condition);
				}
				break;
		}
		if (method != Method.ABC && rest != null) {
			root.setAttribute("rest", rest);
		}
		for (Map.Entry<String, String> v : values.entrySet()) {
			root.addContent(new Element("value").setAttribute("dimension", v.getKey()).setAttribute("element", v.getValue()));
		}
		return new XMLOutputter(Format.getCompactFormat().setOmitDeclaration(true)).outputString(root);
	}

	/**
	 * What is wrong with the configuration, null if nothing: the thresholds rise and lie between 0 and 100, one class more
	 * than thresholds, class names distinct, a count of at least 1, a share between 0 and 100, a readable condition.
	 */
	public String problem() {
		switch (method) {
			case ABC: {
				if (thresholds.isEmpty()) {
					return "An ABC ranking needs at least one threshold";
				}
				double last = 0;
				for (double t : thresholds) {
					if (t <= last || t > 100) {
						return "The thresholds must rise and lie between 0 and 100: " + thresholds;
					}
					last = t;
				}
				if (classes.size() != thresholds.size() + 1) {
					return "An ABC ranking with " + thresholds.size() + " thresholds needs " + (thresholds.size() + 1) + " class names, not " + classes.size();
				}
				if (classes.stream().distinct().count() != classes.size()) {
					return "The class names must differ: " + classes;
				}
				return null;
			}
			case TOP:
				return count < 1 ? "The number of elements must be at least 1" : null;
			case SHARE:
				return share <= 0 || share > 100 ? "The share must lie between 0 and 100" : null;
			case CONDITION:
				try {
					RankingCalculator.Condition.parse(condition);
					return null;
				} catch (IllegalArgumentException e) {
					return e.getMessage();
				}
			default:
				return null;
		}
	}

	/** The names of the elements the tree has besides its members: the ABC classes, or the rest element. */
	public List<String> groupNames() {
		if (method == Method.ABC) {
			return List.copyOf(classes);
		}
		return rest != null ? List.of(rest) : List.of();
	}

	private static String number(double d) {
		return d == Math.rint(d) && !Double.isInfinite(d) ? String.valueOf((long) d) : String.valueOf(d);
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}

	private static <E extends Enum<E>> E enumOf(Class<E> type, String value, E fallback) {
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("Unknown value " + value + " in the ranking's configuration", e);
		}
	}

	private static int intOf(String value, int fallback) {
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Not a whole number in the ranking's configuration: " + value, e);
		}
	}

	static double doubleOf(String value, double fallback) {
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Double.parseDouble(value.trim().replace(',', '.'));
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Not a number in the ranking's configuration: " + value, e);
		}
	}

	public Method getMethod() {
		return method;
	}

	public void setMethod(Method method) {
		this.method = method != null ? method : Method.ABC;
	}

	public boolean isBottom() {
		return bottom;
	}

	public void setBottom(boolean bottom) {
		this.bottom = bottom;
	}

	public String getBase() {
		return base;
	}

	public void setBase(String base) {
		this.base = blankToNull(base);
	}

	public Members getMembers() {
		return members;
	}

	public void setMembers(Members members) {
		this.members = members != null ? members : Members.LEAVES;
	}

	public int getCount() {
		return count;
	}

	public void setCount(int count) {
		this.count = count;
	}

	public double getShare() {
		return share;
	}

	public void setShare(double share) {
		this.share = share;
	}

	public List<Double> getThresholds() {
		return thresholds;
	}

	public void setThresholds(List<Double> thresholds) {
		this.thresholds = new ArrayList<>(thresholds);
	}

	public List<String> getClasses() {
		return classes;
	}

	public void setClasses(List<String> classes) {
		this.classes = new ArrayList<>(classes);
	}

	public String getRest() {
		return rest;
	}

	public void setRest(String rest) {
		this.rest = blankToNull(rest);
	}

	public String getCondition() {
		return condition;
	}

	public void setCondition(String condition) {
		this.condition = blankToNull(condition);
	}

	/** Per dimension name the element the value is read at, in the order given. */
	public Map<String, String> getValues() {
		return values;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof RankingDefinition other && toXml().equals(other.toXml());
	}

	@Override
	public int hashCode() {
		return Objects.hash(toXml());
	}

	@Override
	public String toString() {
		return toXml();
	}
}
