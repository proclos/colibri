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

package com.proclos.etl.core.source.filter;

import java.util.Collection;
import java.util.regex.Pattern;

import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Evaluates if an object rendered as string matches a regular expression held by this evaluator
 * 
 * @author Christian Schwarzinger
 *
 */
public class RegexEvaluator implements IEvaluator {

	private Pattern pattern;
	private boolean isAllMatcher;
	private boolean ignoreCase;

	public RegexEvaluator(String regex, boolean ignoreCase) {
		this.ignoreCase = ignoreCase;
		if (regex == null)
			regex = ".";
		isAllMatcher = regex.trim().equals(".");
		if (ignoreCase) {
			pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
		} else {
			pattern = Pattern.compile(regex);
		}
	}

	public boolean evaluate(Object expression) {
		if (isAllMatcher) {
			return true;
		} else {
			if (expression == null)
				return false;
			else
				return pattern.matcher(expression.toString()).find();
		}
	}

	public <T extends Object> Collection<T> evaluateList(Collection<T> expressions) throws ComponentRuntimeException {
		if (isAllMatcher) {
			return expressions;
		}
		return IEvaluator.super.evaluateList(expressions);
	}

	@Override
	public boolean isIgnoreCase() {
		return ignoreCase;
	}

}
