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
package com.proclos.colibriweb.rest.etl;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The check of an ad-hoc SQL read (ETL API {@code /adhoc/data}) before it runs: one statement that only reads. It is the guard
 * that always applies; the second is a read-only database session ({@code RelationalConnection.setReadOnlySession}), for what
 * a check of the text cannot see (a function with side effects, for example) and where the database supports it.
 * <p>
 * Where SQL dialects read a text differently, the check takes the reading that leaves more of it to be checked: a {@code #}
 * is no comment, {@code --} only one when a blank follows, a backslash escapes only in an {@code E'...'} string, MySQL's
 * {@code /*!...*}{@code /} is code. A dialect difference can so refuse a harmless query, but not let a writing one pass.
 */
final class ReadOnlySql {

    /** What a read may start with. */
    static final Set<String> FIRST_WORDS = Set.of("select", "with", "values", "show", "describe", "desc", "table");

    /**
     * Words that make a statement write or lock, wherever they stand: data-modifying parts of a {@code with}, {@code select
     * ... into} (a new table, MySQL's outfile), {@code for update}, {@code lock in share mode}. Statements that start with
     * anything else (drop, create, grant, call, ...) are refused by their first word.
     */
    static final Set<String> FORBIDDEN_WORDS = Set.of("insert", "update", "delete", "merge", "upsert", "into", "lock");

    private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z_0-9$]*");
    private static final Pattern DOLLAR_TAG = Pattern.compile("\\$([A-Za-z_][A-Za-z_0-9]*)?\\$");

    private ReadOnlySql() {
    }

    /**
     * Refuses (400) a query that is not one statement that only reads. Variables (${name}) left in it count as values.
     */
    static void check(String query) {
        if (query == null || query.isBlank()) {
            throw EtlApiException.badRequest("query: empty");
        }
        String code = code(query.replaceAll("\\$\\{[^{}]*\\}", " 0 "));
        String trimmed = code.strip();
        while (trimmed.endsWith(";")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).strip();
        }
        if (trimmed.indexOf(';') >= 0) {
            throw EtlApiException.badRequest("query: one statement only");
        }
        Matcher words = WORD.matcher(trimmed);
        if (!words.find()) {
            throw EtlApiException.badRequest("query: no statement");
        }
        String first = words.group().toLowerCase(Locale.ROOT);
        if (!FIRST_WORDS.contains(first) || words.start() != leadingParentheses(trimmed)) {
            throw EtlApiException.badRequest("query: only a read (" + String.join(", ", FIRST_WORDS.stream().sorted().toList()) + "); this starts with " + first);
        }
        do {
            String word = words.group().toLowerCase(Locale.ROOT);
            if (FORBIDDEN_WORDS.contains(word)) {
                throw EtlApiException.badRequest("query: '" + word + "' is not allowed in a read (" + String.join(", ", FORBIDDEN_WORDS.stream().sorted().toList())
                        + "; in quotes as a name it is)");
            }
        } while (words.find());
    }

    /** Where the first word may stand: after opening parentheses and blanks, as in "(select ...)". */
    private static int leadingParentheses(String s) {
        int i = 0;
        while (i < s.length() && (s.charAt(i) == '(' || Character.isWhitespace(s.charAt(i)))) {
            i++;
        }
        return i;
    }

    /** The query with comments, string literals and quoted names replaced by blanks: what remains is code. */
    static String code(String sql) {
        StringBuilder out = new StringBuilder(sql.length());
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            char next = i + 1 < n ? sql.charAt(i + 1) : '\0';
            if (c == '-' && next == '-' && (i + 2 >= n || Character.isWhitespace(sql.charAt(i + 2)))) {
                int end = sql.indexOf('\n', i);
                i = end < 0 ? n : end;
                out.append(' ');
            } else if (c == '/' && next == '*') {
                if (i + 2 < n && sql.charAt(i + 2) == '!') { // MySQL: executed, so code; only the markers go
                    i += 3;
                    out.append(' ');
                } else {
                    int end = sql.indexOf("*/", i + 2);
                    i = end < 0 ? n : end + 2;
                    out.append(' ');
                }
            } else if (c == '*' && next == '/') { // end of a MySQL /*! part
                i += 2;
                out.append(' ');
            } else if (c == '\'') {
                boolean escapes = i > 0 && (sql.charAt(i - 1) == 'E' || sql.charAt(i - 1) == 'e') && (i < 2 || !isWordChar(sql.charAt(i - 2)));
                i = endOfQuoted(sql, i, '\'', escapes);
                out.append(' ');
            } else if (c == '"' || c == '`') {
                i = endOfQuoted(sql, i, c, false);
                out.append(' ');
            } else if (c == '$' && (i == 0 || !isWordChar(sql.charAt(i - 1)))) {
                Matcher tag = DOLLAR_TAG.matcher(sql);
                if (tag.find(i) && tag.start() == i) {
                    int end = sql.indexOf(tag.group(), tag.end());
                    i = end < 0 ? n : end + tag.group().length();
                    out.append(' ');
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** The index after the quoted part that starts at {@code start}; a doubled quote stays inside, a backslash escapes only if told. */
    private static int endOfQuoted(String s, int start, char quote, boolean backslashEscapes) {
        int i = start + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (backslashEscapes && c == '\\') {
                i += 2;
            } else if (c == quote) {
                if (i + 1 < s.length() && s.charAt(i + 1) == quote) {
                    i += 2;
                } else {
                    return i + 1;
                }
            } else {
                i++;
            }
        }
        return s.length();
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

}
