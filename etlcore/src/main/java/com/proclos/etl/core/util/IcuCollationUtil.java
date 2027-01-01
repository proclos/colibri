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

package com.proclos.etl.core.util;

import java.util.Locale;

import com.ibm.icu.text.Collator;
import com.ibm.icu.text.Normalizer2;

public class IcuCollationUtil {

    // Thread-safe cached collator instance
    private static final Collator SECONDARY_COLLATOR;

    static {
        // Initialize collator with Root locale (or specify a target language locale)
        SECONDARY_COLLATOR = Collator.getInstance(Locale.ROOT);

        // PRIMARY = Base characters only (ignores case and accents)
        // SECONDARY = Base characters + accents (ignores case)
        // TERTIARY = Base characters + accents + case (Default)
        SECONDARY_COLLATOR.setStrength(Collator.SECONDARY);

        // Freeze makes the object completely thread-safe for concurrent lookups
        SECONDARY_COLLATOR.freeze();
    }

    // NFKC collapses compatibility characters (like non-breaking spaces and symbols)
    private static final Normalizer2 FOLD_AND_NFKC = Normalizer2.getNFKCCasefoldInstance();

    /** The key of a name: case folded, compatibility characters replaced (NFKC), trimmed. The name itself if it is one already. */
    public static String sanitize(final String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        return fastTrim(FOLD_AND_NFKC.isNormalized(input) ? input : FOLD_AND_NFKC.normalize(input));
    }

    /**
     * High-speed native pointer trim to optimize the fast-path string extraction
     */
    public static String fastTrim(final String str) {
        int start = 0;
        int end = str.length();

        while (start < end && Character.isWhitespace(str.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(str.charAt(end - 1))) {
            end--;
        }

        return (start > 0 || end < str.length()) ? str.substring(start, end) : str;
    }

    public static int compare(String str1, String str2) {
        if (str1 == null || str2 == null) {
            return str1 == str2 ? 0 : (str1 == null ? -1 : 1);
        }
        return SECONDARY_COLLATOR.compare(str1, str2);
    }
}