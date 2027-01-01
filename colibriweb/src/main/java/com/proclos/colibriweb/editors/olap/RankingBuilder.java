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

package com.proclos.colibriweb.editors.olap;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.RankingDefinition;
import com.proclos.colibriweb.olap.RankingDefinition.Members;
import com.proclos.colibriweb.olap.RankingDefinition.Method;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Errors;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

/**
 * The form of a ranking element in the dynamic element panel ({@code dynamicPanel/rankingPanel.xhtml}): the configuration
 * ({@link RankingDefinition}) field by field, written back to the element's script on every change. What the form cannot
 * check while typing (a base or an element that is not there) is listed by {@link #getProblem()}.
 */
public class RankingBuilder implements IElementAccessProvider, Serializable {

	private static final long serialVersionUID = 1L;

	private static final Logger log = LogManager.getLogger(RankingBuilder.class);

	/** One element the value is read at: a dimension of the database and an element of it. */
	public static class ValueRow implements Serializable {
		private static final long serialVersionUID = 1L;
		private String dimension;
		private String element;

		public ValueRow(String dimension, String element) {
			this.dimension = dimension;
			this.element = element;
		}

		public String getDimension() {
			return dimension;
		}

		public void setDimension(String dimension) {
			this.dimension = dimension;
		}

		public String getElement() {
			return element;
		}

		public void setElement(String element) {
			this.element = element;
		}
	}

	private final transient DynamicDimension dim;
	private final RankingDefinition definition;
	private final List<ValueRow> values = new ArrayList<>();
	private String readProblem;
	private String problem;
	private transient Runnable changeListener;

	public RankingBuilder(DynamicDimension dim, String script) {
		this.dim = dim;
		RankingDefinition parsed;
		try {
			parsed = RankingDefinition.isRanking(script) ? RankingDefinition.parse(script) : new RankingDefinition();
		} catch (IllegalArgumentException e) {
			readProblem = e.getMessage() + " (the defaults are shown)";
			parsed = new RankingDefinition();
		}
		this.definition = parsed;
		for (Map.Entry<String, String> v : definition.getValues().entrySet()) {
			values.add(new ValueRow(v.getKey(), v.getValue()));
		}
		if (values.isEmpty()) {
			values.add(new ValueRow(null, null)); // the measure: always given (plan olap-abc-analysis.md §9 Q1)
		}
		problem = check();
	}

	public void setChangeListener(Runnable changeListener) {
		this.changeListener = changeListener;
	}

	/** After a field changed: the configuration to the element, the preview recalculated. */
	public void notifyChange() {
		problem = check();
		if (changeListener != null) {
			changeListener.run();
		}
	}

	@Override
	public void save(DynamicAccessUI<?> holder, boolean allowNameAutoUpdate) {
		IDynamicAccess element = holder.getElement();
		element.setScript(getConfig());
		element.getElementFilters().clear(); // left over from another type: a ranking has no rule rows
	}

	/** The configuration as stored in the script. */
	public String getConfig() {
		definition.getValues().clear();
		for (ValueRow v : values) {
			if (v.getDimension() != null && !v.getDimension().isBlank() && v.getElement() != null && !v.getElement().isBlank()) {
				definition.getValues().put(v.getDimension().trim(), v.getElement().trim());
			}
		}
		return definition.toXml();
	}

	/** What is wrong with the configuration, null if nothing. */
	public String getProblem() {
		return readProblem != null ? readProblem : problem;
	}

	private String check() {
		getConfig(); // the values into the definition
		String p = definition.problem();
		if (p != null) {
			return p;
		}
		try {
			if (definition.getBase() != null && dim != null && dim.getElementByName(definition.getBase()) == null) {
				return "The base " + definition.getBase() + " is not an element of dimension " + dim.getName();
			}
			if (definition.getValues().isEmpty()) {
				return "Name the measure the elements are ranked by: a dimension and its element";
			}
			IDatabase database = dim != null ? dim.getDatabase() : null;
			for (Map.Entry<String, String> v : definition.getValues().entrySet()) {
				if (dim != null && v.getKey().equals(dim.getName())) {
					return "The ranked dimension itself takes no element";
				}
				IDimension d = database != null ? database.getDimensionByName(v.getKey()) : null;
				if (database != null && d == null) {
					return "The database has no dimension " + v.getKey();
				}
				boolean dynamic = v.getValue().startsWith(DimensionMetadataUtil.DYNPREFIX) || v.getValue().startsWith(DimensionMetadataUtil.SYNPREFIX);
				if (d != null && !dynamic && d.getElementByName(v.getValue()) == null) {
					return "Dimension " + v.getKey() + " has no element " + v.getValue();
				}
			}
		} catch (RuntimeException e) {
			log.debug("Ranking not checked: " + Errors.describe(e));
		}
		return null;
	}

	/** The database's dimensions a value can be read at: all but this one and the system dimensions. */
	public List<String> getDimensions() {
		List<String> names = new ArrayList<>();
		try {
			IDatabase database = dim.getDatabase();
			for (IDimension d : database.getDimensions()) {
				if (!d.getName().startsWith("#") && !d.getName().equals(dim.getName())) {
					names.add(d.getName());
				}
			}
		} catch (RuntimeException e) {
			log.debug("Dimensions not listed: " + Errors.describe(e));
		}
		names.sort(String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	public void addValue() {
		values.add(new ValueRow(null, null));
	}

	public void removeValue(ValueRow row) {
		values.remove(row);
		notifyChange();
	}

	public List<ValueRow> getValues() {
		return values;
	}

	public List<Method> getMethods() {
		return Arrays.asList(Method.values());
	}

	public String methodLabel(Method method) {
		return switch (method) {
			case ABC -> "ABC classes";
			case TOP -> "Top N";
			case SHARE -> "Top share";
			case CONDITION -> "Condition";
		};
	}

	public boolean isAbc() {
		return definition.getMethod() == Method.ABC;
	}

	public Method getMethod() {
		return definition.getMethod();
	}

	public void setMethod(Method method) {
		definition.setMethod(method);
	}

	public boolean isBottom() {
		return definition.isBottom();
	}

	public void setBottom(boolean bottom) {
		definition.setBottom(bottom);
	}

	public String getBase() {
		return definition.getBase();
	}

	public void setBase(String base) {
		definition.setBase(base);
	}

	public boolean isChildren() {
		return definition.getMembers() == Members.CHILDREN;
	}

	public void setChildren(boolean children) {
		definition.setMembers(children ? Members.CHILDREN : Members.LEAVES);
	}

	public int getCount() {
		return definition.getCount();
	}

	public void setCount(int count) {
		definition.setCount(count);
	}

	public double getShare() {
		return definition.getShare();
	}

	public void setShare(double share) {
		definition.setShare(share);
	}

	/** The thresholds as typed: percentages separated by commas ("80, 95"). */
	public String getThresholds() {
		return String.join(", ", definition.getThresholds().stream().map(t -> t == Math.rint(t) ? String.valueOf(t.longValue()) : String.valueOf(t)).toList());
	}

	public void setThresholds(String thresholds) {
		List<Double> list = new ArrayList<>();
		if (thresholds != null) {
			for (String t : thresholds.split("[,;\\s]+")) {
				if (!t.isBlank()) {
					try {
						list.add(Double.parseDouble(t.trim()));
					} catch (NumberFormatException e) {
						list.add(-1.0); // reported by the check: thresholds between 0 and 100
					}
				}
			}
		}
		definition.setThresholds(list);
	}

	/** The class names as typed, separated by commas ("A, B, C"). */
	public String getClasses() {
		return String.join(", ", definition.getClasses());
	}

	public void setClasses(String classes) {
		definition.setClasses(classes == null ? List.of()
				: Arrays.stream(classes.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
	}

	public String getRest() {
		return definition.getRest();
	}

	public void setRest(String rest) {
		definition.setRest(rest);
	}

	public String getCondition() {
		return definition.getCondition();
	}

	public void setCondition(String condition) {
		definition.setCondition(condition);
	}
}
