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

package com.proclos.colibriweb.system.config;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

public class FilterCondition {

	private String definition;
	private boolean shortNotation;
	private Supplier<String> valueProvider;
	private boolean fromData;

	public FilterCondition(String definition, boolean shortNotation) {
		setDefinition(definition);
		setShortNotation(shortNotation);
	}

	/** A condition built from a stored value: never evaluated as an expression, whatever the value says. */
	public static FilterCondition fromData(String definition) {
		FilterCondition condition = new FilterCondition(definition, true);
		condition.fromData = true;
		return condition;
	}

	/** The condition for the query; {@code expressions} evaluates the {@code #{...}} of a condition of the module configuration. */
	public String resolve(UnaryOperator<String> expressions) {
		return fromData ? getDefinition() : expressions.apply(getDefinition());
	}

	public String getDefinition() {
		return valueProvider == null ? definition : definition + valueProvider.get();
	}

	public boolean isShortNotation() {
		return shortNotation;
	}

	public void setDefinition(String definition) {
		this.definition = definition;
	}

	public void setShortNotation(boolean shortNotation) {
		this.shortNotation = shortNotation;
	}

	public Supplier<String> getValueProvider() {
		return valueProvider;
	}

	public void setValueProvider(Supplier<String> valueProvider) {
		this.valueProvider = valueProvider;
	}

}
