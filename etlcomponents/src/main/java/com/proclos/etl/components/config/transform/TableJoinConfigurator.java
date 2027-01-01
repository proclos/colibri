/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.components.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.List;
import java.util.ArrayList;

import org.jdom2.Element;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.Row;

public class TableJoinConfigurator extends TableSourceConfigurator implements ITransformConfigurator {

	public enum Conditions {
		EQ, NE, LE, LT, GT, GE
	}

	public class Key {
		private String name;
		private boolean constant;

		public Key(Element key) {
			String nameref = key.getAttributeValue("nameref");
			String constant = key.getAttributeValue("constant");
			if (nameref != null) {
				this.name = nameref;
				this.constant = false;
			} else {
				this.name = constant;
				this.constant = true;
			}
		}

		public String getName() {
			return name;
		}

		public boolean isConstant() {
			return constant;
		}
	}

	public class Match {

		private String leftSource;
		private String rightSource;
		private Key leftKey;
		private Key rightKey;
		private String condition;

		public Match(String leftSource, Key leftKey, String rightSource, Key rightKey, String condition) {
			this.leftSource = leftSource;
			this.rightSource = rightSource;
			this.leftKey = leftKey;
			this.rightKey = rightKey;
			this.condition = condition;
		}

		public Key getLeftKey() {
			return leftKey;
		}

		public Key getRightKey() {
			return rightKey;
		}

		public String getLeftSource() {
			return leftSource;
		}

		public String getRightSource() {
			return rightSource;
		}

		public boolean containsSources(List<String> sources) {
			for (String source : sources) {
				if (leftSource.equals(source) || rightSource.equals(source))
					return true;
			}
			return false;
		}

		public Conditions getCondition() {
			return Conditions.valueOf(condition);
		}

		public String getConditionOperator() {
			switch (Conditions.valueOf(condition)) {
			case EQ:
				return "=";
			case NE:
				return "!=";
			case LE:
				return "<=";
			case LT:
				return "<";
			case GE:
				return ">=";
			case GT:
				return ">";
			default:
				return "=";
			}
		}

	}

	public class JoinDefinition {
		private String leftSource;
		private String rightSource;
		private String type;
		private boolean isDistinct;
		private List<Match> matches = new ArrayList<Match>();

		public JoinDefinition(String leftSource, String rightSource, String type, boolean isDistinct) {
			this.leftSource = leftSource;
			this.rightSource = rightSource;
			this.type = type;
			this.isDistinct = isDistinct;
		}

		public String getLeftSource() {
			return leftSource;
		}

		public String getRightSource() {
			return rightSource;
		}

		public String getType() {
			return type;
		}

		protected void addMatch(Match match) {
			matches.add(match);
		}

		public List<Match> getMatches() {
			return matches;
		}

		public void setType(String type) {
			this.type = type;
		}

		// The right join source does have only one value for each key
		public boolean isDisctinct() {
			return isDistinct;
		}

		public JoinDefinition clone() {
			JoinDefinition result = new JoinDefinition(leftSource, rightSource, type, isDistinct);
			result.matches = this.matches;
			return result;
		}
	}

	private Row row;
	private TransformConfigUtil util;

	public Row getRow() throws ComponentRuntimeException {
		return row;
	}

	public List<IComponent> getSources() throws ConfigurationException {
		return util.getSources();
	}

	public List<IComponent> getFunctions() throws ConfigurationException {
		return util.getFunctions();
	}

	private String getSourceName(String name) throws ConfigurationException {
		// compensate for intermediate view layer.
		IComponent c = util.getSourcesLookup().get(name);
		if (c != null)
			return c.getName();
		throw new ConfigurationException("Source " + name + " not found.");
	}

	public List<JoinDefinition> getJoins() throws ConfigurationException {
		List<Element> joins = getChildren(getXML(), "join");
		ArrayList<JoinDefinition> definitions = new ArrayList<JoinDefinition>();
		for (Element join : joins) {
			Element left;
			Element right;
			String joinType = join.getAttributeValue("type", "inner").toLowerCase();
			if (joinType.equals("right outer")) { // switch left/right and use left outer join
				left = join.getChild("right");
				right = join.getChild("left");
				joinType = "left outer";
			} else { // use left / right as defined
				left = join.getChild("left");
				right = join.getChild("right");
			}
			// compensate for intermediate view layer.
			String leftName = getSourceName(left.getAttributeValue("nameref"));
			String rightName = getSourceName(right.getAttributeValue("nameref"));
			boolean isDistinct = Boolean.parseBoolean(join.getAttributeValue("unique", "false"));
			JoinDefinition def = new JoinDefinition(leftName, rightName, joinType, isDistinct);
			List<Element> leftkeys = getChildren(left, "key");
			List<Element> rightkeys = getChildren(right, "key");
			List<Element> conditions = getChildren(join, "condition");
			if (leftkeys.size() != rightkeys.size()) {
				throw new ConfigurationException("Number of left keys should be equal to the number of right keys.");
			}
			if (leftkeys.size() < conditions.size()) {
				throw new ConfigurationException("Number of conditions should be less or equal to the number of keys.");
			}
			for (int i = 0; i < leftkeys.size(); i++) {
				Element leftKey = leftkeys.get(i);
				Element rightKey = rightkeys.get(i);
				String condition = Conditions.EQ.toString();
				if (i < conditions.size())
					condition = conditions.get(i).getAttributeValue("type", condition).toUpperCase();
				def.addMatch(new Match(leftName, new Key(leftKey), rightName, new Key(rightKey), condition));
			}
			definitions.add(def);
		}
		return definitions;
	}

	public boolean persist() {
		return getXML().getChild("joins").getAttributeValue("persist", "false").equalsIgnoreCase("true");
	}

	public void configure() throws ConfigurationException {
		try {
			setName(getXML().getAttributeValue("name"));
			util = new TransformConfigUtil(getXML(), getLocator(), getContext());
			setAliasMap(new AliasMap());
		} catch (Exception e) {
			throw new ConfigurationException("Failed to configure transform " + getName() + ": " + Errors.describe(e), e);
		}
	}
}
