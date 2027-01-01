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

package com.proclos.etl.components.config.extract;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.scriptapi.ScriptExecutor;
import com.proclos.etl.core.source.filter.Conditions;
import com.proclos.etl.core.source.filter.IEvaluator;
import com.proclos.etl.core.source.filter.ScriptEvaluator;
import com.proclos.etl.core.source.filter.RowFilter.Operators;
import com.proclos.etl.core.util.NamingUtil;

public class DimensionFilterDefinition extends Conditions<TreeCondition> {

	public static enum FilterModes {
		rootToBases, rootToNodes, rootToConsolidates, nodesToBases, onlyBases, onlyNodes, onlyRoots
	}

	/** The element that holds the conditions of one block. */
	public static final String BLOCK = "conditions";

	private static final String CONDITION = "condition"; // in old configurations, the element was named after its type

	private String name = "default";
	private int block = 0; // the block that conditions are being added to
	private final FilterModes defaultMode; // of conditions without a mode

	public DimensionFilterDefinition(IContext context, Element config, Element scripts) throws ConfigurationException {
		this(context, config, scripts, FilterModes.onlyNodes);
	}

	/**
	 * @param defaultMode the mode of conditions that name none, as declared in the XSD of the component
	 */
	public DimensionFilterDefinition(IContext context, Element config, Element scripts, FilterModes defaultMode) throws ConfigurationException {
		super();
		this.defaultMode = defaultMode;
		init(context, config, scripts);
	}

	public String getName() {
		return name;
	}

	protected TreeCondition createCondition() {
		return new TreeCondition();
	}

	/**
	 * The conditions of a block form one list, whatever they compare (the element name or an attribute): they are
	 * applied in order. The keys of this definition ({@link #getFieldNames()}) are therefore its blocks, not fields.
	 * (Until 2026-10 a logical operator could group conditions by attribute instead.)
	 */
	protected String getConditionKey(String name) {
		return "block" + block;
	}

	public TreeCondition addTreeCondition(String mode, IEvaluator evaluator, FilterModes m, String fieldName) {
		TreeCondition fad = super.addCondition(mode, evaluator, fieldName);
		fad.mode = m;
		return fad;
	}

	protected String findScript(String name, Element scripts) throws ConfigurationException {
		if (scripts != null) {
			List<Element> scriptElements = scripts.getChildren("script");
			for (int i = 0; i < scriptElements.size(); i++) {
				Element scriptElement = scriptElements.get(i);
				if (scriptElement.getAttributeValue("name").equalsIgnoreCase(name)) {
					return scriptElement.getText();
				}
			}
		}
		throw new ConfigurationException("Script with name " + name + " is not found.");
	}

	/**
	 * Reads the blocks of a dimension. Each {@code conditions} element is a block; conditions that stand directly
	 * under the dimension (the notation before blocks, and the one KJUB's single-block rule sets use) form one
	 * block of their own. The blocks' results are united by the filter.
	 */
	protected void init(IContext context, Element dimension, Element scripts) throws ConfigurationException {
		if (dimension != null) {
			name = dimension.getAttributeValue("name");
			int blocks = 0;
			for (Element child : dimension.getChildren()) {
				if (BLOCK.equals(child.getName())) {
					block = ++blocks;
					for (Element op : child.getChildren()) {
						addCondition(context, op, scripts);
					}
				} else {
					block = 0;
					addCondition(context, child, scripts);
				}
			}
			block = 0;
		}
	}

	private void addCondition(IContext context, Element op, Element scripts) throws ConfigurationException {
		Operators operator = Operators.valueOf(op.getAttributeValue("operator", Operators.like.toString()));
		String value = op.getAttributeValue("value");
		boolean ignoreCase = Boolean.parseBoolean(op.getAttributeValue("ignoreCase", String.valueOf(!operator.equals(Operators.like)))); // backwards compatibility

		String searchAttribute = op.getAttributeValue("attribute");
		String searchColumn = NamingUtil.getElementnameElement();
		if (!StringUtils.isAllBlank(searchAttribute)) {
			searchColumn = searchAttribute;
		}

		FilterModes mode = FilterModes.valueOf(op.getAttributeValue("mode", defaultMode.toString()));

		IEvaluator evaluator = null;
		switch (operator) {
		case script:
			evaluator = new ScriptEvaluator(context, findScript(value, scripts), ScriptExecutor.GROOVY);
			break;
		case inLevelRange:
			searchColumn = NamingUtil.getElementnameElement(); // ignore any attribute value
			// fallthrough
		default:
			evaluator = operator.getEvaluator(value, ignoreCase);
		}
		TreeCondition c = addTreeCondition(op.getAttributeValue("type", CONDITION.equals(op.getName()) ? "accept" : op.getName()), evaluator, mode, searchColumn);
		c.id = op.getAttributeValue("id");
	}

}
