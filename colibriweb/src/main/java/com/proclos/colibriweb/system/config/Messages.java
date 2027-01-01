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

import static io.quarkus.qute.TemplateExtension.ANY;

import java.util.Locale;
import java.util.ResourceBundle;

import io.quarkus.qute.TemplateExtension;
import io.quarkus.qute.TemplateExtension.TemplateAttribute;

@TemplateExtension(namespace = "i18n")
public class Messages {

    @TemplateExtension(namespace = "i18n", matchName = ANY)
    static String message(String key, @TemplateAttribute("locale") Object localeAttr) {
        Locale locale = localeAttr instanceof Locale ? (Locale) localeAttr : Locale.getDefault();
        return ResourceBundle.getBundle("messages", locale).getString(key);
    }

    public static String message(String key) {
        Locale locale = Locale.getDefault();
        ResourceBundle bundle = ResourceBundle.getBundle("messages", locale);
        if (key == null) {
            return "Null Pointer Exception.";
        }
        if (bundle != null && bundle.containsKey(key)) {
            return bundle.getString(key);
        }
        return key;
    }
}