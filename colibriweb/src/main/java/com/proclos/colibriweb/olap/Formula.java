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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleBinaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The formula of a dynamic element (Element Selection with the operation SCRIPT), e.g.
 * {@code return Employees ? Total_Pay / Employees : 0}. It only calculates: everything is a double, a condition is true when it
 * is not 0, a comparison gives 1 or 0.
 * <pre>
 * formula   = ["return"] expr {";"}
 * expr      = or ["?" expr ":" expr]
 * or, and   = "||", "&&"; then == != ; then < <= > >= ; then + - ; then * / %
 * unary     = ("-" | "+" | "!") unary | primary ["**" unary]
 * primary   = number | name | "[" any name "]" | function "(" expr {"," expr} ")" | "(" expr ")"
 * function  = abs | min | max | round (round(x) or round(x, digits))
 * </pre>
 * A name is the element's name, with {@code _} for a space; in square brackets it is written as it is. Comments are
 * {@code // ...} and {@code /* ... *}{@code /}. Immutable.
 */
public final class Formula {

	/** What is wrong with a formula, for the person who wrote it. */
	public static class FormulaException extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;

		FormulaException(String message) {
			super(message);
		}
	}

	private interface Node {
		double value(Map<String, Double> values);
	}

	private static final Pattern COMMENT = Pattern.compile("//[^\\r\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
	private static final Pattern NUMBER = Pattern.compile("(\\d+(\\.\\d+)?|\\.\\d+)([eE][+-]?\\d+)?");
	private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{Nd}_]*");
	/** Keep reading and calculating, both recursive, far from the end of the thread's stack. */
	private static final int MAX_DEPTH = 100;
	private static final int MAX_NODES = 1000;

	private final Node root;
	private final Set<String> names;

	private Formula(Node root, Set<String> names) {
		this.root = root;
		this.names = names;
	}

	/** Reads a formula; FormulaException when it is none. */
	public static Formula parse(String text) {
		return new Parser(text == null ? "" : text).formula();
	}

	/** The variable of an element: its name with {@code _} for spaces. */
	public static String variable(String elementName) {
		return elementName.replace(' ', '_');
	}

	/** The values of the elements by name as {@link #value} takes them. */
	public static Map<String, Double> variables(Map<String, Double> byElementName) {
		Map<String, Double> result = new HashMap<>();
		byElementName.forEach((name, value) -> result.put(variable(name), value));
		return result;
	}

	/** The result for the values by {@link #variable}; FormulaException for a name without one. */
	public double value(Map<String, Double> values) {
		return root.value(values);
	}

	/** What is wrong with a formula over these elements, null when nothing is. */
	public static String problem(String text, Collection<String> elementNames) {
		Formula formula;
		try {
			formula = parse(text);
		} catch (FormulaException e) {
			return e.getMessage();
		}
		Set<String> known = new LinkedHashSet<>();
		elementNames.forEach(n -> known.add(variable(n)));
		for (String name : formula.names) {
			if (!known.contains(name)) {
				return "the formula uses " + name + ", which is not among the selected elements ("
						+ (known.isEmpty() ? "none" : String.join(", ", known)) + ")";
			}
		}
		return null;
	}

	private static double truth(boolean value) {
		return value ? 1 : 0;
	}

	private static final class Parser {

		private final String text;
		private final Set<String> names = new LinkedHashSet<>();
		private int pos;
		private int depth;
		private int nodes;

		Parser(String text) {
			// blanks instead of comments: the positions in messages stay right
			this.text = COMMENT.matcher(text).replaceAll(m -> " ".repeat(m.group().length()));
		}

		Formula formula() {
			String first = name();
			if (first != null && !first.equals("return")) {
				pos -= first.length();
			}
			if (atEnd()) {
				throw new FormulaException("the formula is empty");
			}
			Node root = expr();
			while (take(";")) {
				// the end of the formula
			}
			if (!atEnd()) {
				throw unexpected();
			}
			return new Formula(root, names);
		}

		private Node expr() {
			enter();
			Node condition = or();
			if (take("?")) {
				Node then = expr();
				require(":");
				Node otherwise = expr();
				condition = choice(condition, then, otherwise);
			}
			depth--;
			return condition;
		}

		private static Node choice(Node condition, Node then, Node otherwise) {
			return v -> condition.value(v) != 0 ? then.value(v) : otherwise.value(v);
		}

		private Node or() {
			Node left = and();
			while (take("||")) {
				Node a = left;
				Node b = and();
				left = node(v -> truth(a.value(v) != 0 || b.value(v) != 0));
			}
			return left;
		}

		private Node and() {
			Node left = equality();
			while (take("&&")) {
				Node a = left;
				Node b = equality();
				left = node(v -> truth(a.value(v) != 0 && b.value(v) != 0));
			}
			return left;
		}

		private Node equality() {
			Node left = comparison();
			while (true) {
				if (take("==")) {
					left = binary(left, comparison(), (a, b) -> truth(a == b));
				} else if (take("!=")) {
					left = binary(left, comparison(), (a, b) -> truth(a != b));
				} else {
					return left;
				}
			}
		}

		private Node comparison() {
			Node left = sum();
			while (true) {
				if (take("<=")) {
					left = binary(left, sum(), (a, b) -> truth(a <= b));
				} else if (take(">=")) {
					left = binary(left, sum(), (a, b) -> truth(a >= b));
				} else if (take("<")) {
					left = binary(left, sum(), (a, b) -> truth(a < b));
				} else if (take(">")) {
					left = binary(left, sum(), (a, b) -> truth(a > b));
				} else {
					return left;
				}
			}
		}

		private Node sum() {
			Node left = product();
			while (true) {
				if (take("+")) {
					left = binary(left, product(), (a, b) -> a + b);
				} else if (take("-")) {
					left = binary(left, product(), (a, b) -> a - b);
				} else {
					return left;
				}
			}
		}

		private Node product() {
			Node left = unary();
			while (true) {
				if (take("*")) {
					left = binary(left, unary(), (a, b) -> a * b);
				} else if (take("/")) {
					left = binary(left, unary(), (a, b) -> a / b);
				} else if (take("%")) {
					left = binary(left, unary(), (a, b) -> a % b);
				} else {
					return left;
				}
			}
		}

		private Node unary() {
			enter();
			Node result;
			if (take("-")) {
				Node a = unary();
				result = node(v -> -a.value(v));
			} else if (take("+")) {
				result = unary();
			} else if (take("!")) {
				Node a = unary();
				result = node(v -> truth(a.value(v) == 0));
			} else {
				result = primary();
				if (take("**")) {
					result = binary(result, unary(), Math::pow);
				}
			}
			depth--;
			return result;
		}

		private Node primary() {
			if (take("(")) {
				Node inner = expr();
				require(")");
				return inner;
			}
			if (take("[")) {
				int end = text.indexOf(']', pos);
				if (end < 0) {
					throw new FormulaException("the ] after the name at position " + pos + " is missing");
				}
				String name = text.substring(pos, end).strip();
				pos = end + 1;
				return element(variable(name));
			}
			Matcher number = NUMBER.matcher(text).region(pos, text.length());
			if (number.lookingAt()) {
				pos = number.end();
				double constant = Double.parseDouble(number.group());
				return node(v -> constant);
			}
			int start = pos;
			String name = name();
			if (name == null) {
				throw unexpected();
			}
			if (!peek("(")) {
				return element(name);
			}
			return function(name, start);
		}

		private Node element(String name) {
			names.add(name);
			return node(v -> {
				Double value = v.get(name);
				if (value == null) {
					throw new FormulaException("no value for " + name);
				}
				return value;
			});
		}

		private Node function(String name, int start) {
			if (name.equals("if")) {
				throw new FormulaException("there is no \"if\" in a formula; write: condition ? value : other value");
			}
			if (!Set.of("abs", "min", "max", "round").contains(name)) {
				throw new FormulaException("there is no function " + name + " (position " + (start + 1) + "); there are abs, min, max and round");
			}
			require("(");
			Node result = expr();
			int arguments = 1;
			while (take(",")) {
				Node next = expr();
				arguments++;
				result = switch (name) {
				case "min" -> binary(result, next, Math::min);
				case "max" -> binary(result, next, Math::max);
				default -> binary(result, next, Formula::round);
				};
			}
			require(")");
			boolean several = name.equals("min") || name.equals("max");
			if (several ? arguments < 2 : arguments > (name.equals("round") ? 2 : 1)) {
				throw new FormulaException(name + " takes " + (several ? "two or more values" : name.equals("round") ? "a value and, if wanted, the number of decimals" : "one value"));
			}
			Node a = result;
			return name.equals("abs") ? node(v -> Math.abs(a.value(v)))
					: name.equals("round") && arguments == 1 ? node(v -> round(a.value(v), 0)) : a;
		}

		private Node binary(Node a, Node b, DoubleBinaryOperator operator) {
			return node(v -> operator.applyAsDouble(a.value(v), b.value(v)));
		}

		private Node node(Node node) {
			if (++nodes > MAX_NODES) {
				throw new FormulaException("the formula is too long");
			}
			return node;
		}

		private void enter() {
			if (++depth > MAX_DEPTH) {
				throw new FormulaException("the formula is nested too deeply");
			}
		}

		private String name() {
			skipBlanks();
			Matcher m = NAME.matcher(text).region(pos, text.length());
			if (!m.lookingAt()) {
				return null;
			}
			pos = m.end();
			return m.group();
		}

		private void skipBlanks() {
			while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
				pos++;
			}
		}

		private boolean atEnd() {
			skipBlanks();
			return pos == text.length();
		}

		private boolean peek(String token) {
			skipBlanks();
			return text.startsWith(token, pos) && !(token.equals("*") && text.startsWith("**", pos));
		}

		private boolean take(String token) {
			if (!peek(token)) {
				return false;
			}
			pos += token.length();
			skipBlanks();
			return true;
		}

		private void require(String token) {
			if (!take(token)) {
				throw atEnd() ? new FormulaException("a " + token + " is missing at the end of the formula")
						: new FormulaException("a " + token + " is expected " + here());
			}
		}

		private FormulaException unexpected() {
			if (atEnd()) {
				return new FormulaException("the formula ends too early");
			}
			return new FormulaException("unexpected " + here());
		}

		/** Where the parser stands, e.g. {@code "Profit" at position 7}. */
		private String here() {
			int at = pos;
			String word = name();
			pos = at;
			if (word == null) {
				word = new String(Character.toChars(text.codePointAt(at)));
			}
			String hint = word.equals("=") ? "; two values are compared with =="
					: at > 0 && Character.isLetter(text.codePointAt(at)) ? "; a space in an element's name is written as _, or the name in square brackets: [Gross Profit]"
					: "";
			return "\"" + word + "\" at position " + (at + 1) + hint;
		}
	}

	private static double round(double value, double digits) {
		if (Double.isNaN(value) || Double.isInfinite(value)) {
			return value;
		}
		int scale = (int) Math.max(-15, Math.min(15, digits));
		return java.math.BigDecimal.valueOf(value).setScale(scale, java.math.RoundingMode.HALF_UP).doubleValue();
	}
}
