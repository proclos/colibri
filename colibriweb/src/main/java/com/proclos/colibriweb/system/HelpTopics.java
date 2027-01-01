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

package com.proclos.colibriweb.system;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

/**
 * The help topics of the application's panels: topic id to its address in the help site (/docs/, built from
 * resource/doc). The only place that knows the site's layout; templates name topic ids
 * ({@code colibri:helpLink topic="..."}). A topic's section carries the topic id as its anchor, so
 * {@code help-topics.properties} only lists the page per topic; the private part's scopes add theirs in
 * {@code help-topics-extension.properties}.
 */
@Named("helpTopics")
@ApplicationScoped
public class HelpTopics {

    public static final String RESOURCE = "help-topics.properties";
    /** The topics of the private part's scopes, where the build has it (a public build doesn't). */
    public static final String EXTENSION = "help-topics-extension.properties";
    static final String SITE = "/docs/";
    static final String START_PAGE = SITE + "index.html";

    private final Properties pages = load();

    static Properties load() {
        Properties properties = new Properties();
        for (String resource : new String[] { RESOURCE, EXTENSION }) {
            try (InputStream in = HelpTopics.class.getClassLoader().getResourceAsStream(resource)) {
                if (in != null) {
                    properties.load(in);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return properties;
    }

    /** The address of a topic's section; the help's start page for an unknown topic. */
    public String url(String topic) {
        String page = topic == null ? null : pages.getProperty(topic);
        return page == null ? START_PAGE : SITE + page + "#" + topic;
    }
}
