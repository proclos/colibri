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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.proclos.colibriweb.system.PageThemes;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IElement;

/**
 * The label of an element whose name holds a date placeholder.
 * <p>
 * The name of a dynamic time element may name the dates it stands for today: {@code {start}} and {@code {end}}
 * are its first and last day, as {@code dd.MM.yyyy} or in a pattern of its own ({@code {end:dd.MM.}}), e.g.
 * "Aktuelles Jahr bis {end:dd.MM.}". The element keeps its name, which is what Views, filters and layouts refer
 * to; when it is built (OlapTimeUtil) the name with the dates filled in is stored on it as the attribute
 * {@link DimensionMetadataUtil#ATT_LABEL}, and that is what is shown wherever the name would be.
 * <p>
 * On portal pages of a theme with {@code label.dynamicMarker=hide} the marker the element tree puts before a dynamic
 * element's name ("*" global, "·" view-local) is left out as well: the page names what it shows, not how it is built.
 */
public final class ElementLabel {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(start|end)(?::([^{}]+))?\\}");
    private static final String DEFAULT_PATTERN = "dd.MM.yyyy";

    private ElementLabel() {
    }

    public static boolean hasPlaceholder(String name) {
        return name != null && name.indexOf('{') >= 0 && PLACEHOLDER.matcher(name).find();
    }

    /** The name with its placeholders filled in; one with a pattern that can't be used stays as written. */
    public static String resolve(String name, LocalDate start, LocalDate end, Locale locale) {
        if (!hasPlaceholder(name)) {
            return name;
        }
        Matcher matcher = PLACEHOLDER.matcher(name);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            LocalDate date = "start".equals(matcher.group(1)) ? start : end;
            String text = matcher.group();
            if (date != null) {
                try {
                    String pattern = matcher.group(2) == null ? DEFAULT_PATTERN : matcher.group(2);
                    text = DateTimeFormatter.ofPattern(pattern, locale != null ? locale : Locale.getDefault()).format(date);
                } catch (RuntimeException e) {
                    // not a date pattern, or one that asks for more than a date has
                }
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(text));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** What is shown for the element where its name would be: its label if it has one, its name otherwise. */
    public static String of(IElement element) {
        String label = labelOf(element);
        // the cheap test first: this runs for every label of a table
        return isMarked(label) && PageThemes.currentHidesDynamicMarker() ? unmarked(label) : label;
    }

    /** Whether the text starts with the marker of a dynamic element. */
    public static boolean isMarked(String text) {
        return text != null && (text.startsWith(DimensionMetadataUtil.DYNPREFIX) || text.startsWith(DimensionMetadataUtil.SYNPREFIX));
    }

    /** The text without the marker of a dynamic element. */
    public static String unmarked(String text) {
        String result = text == null ? "" : text.trim();
        return isMarked(result) ? result.substring(1).trim() : result;
    }

    private static String labelOf(IElement element) {
        String name = element.getName();
        if (name == null || name.indexOf('{') < 0) {
            // a backend whose names are identifiers gives a caption (XMLA: [Store].[USA] is shown as USA)
            String caption = element.getCaption();
            return caption != null && !caption.isEmpty() ? caption : name;
        }
        try {
            Object label = element.getAttributeValue(DimensionMetadataUtil.ATT_LABEL);
            if (label != null && !label.toString().isEmpty()) {
                return label.toString();
            }
        } catch (RuntimeException e) {
            // an element of a tree that doesn't know the attribute
        }
        return name;
    }
}
