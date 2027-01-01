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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The help links of the panels must lead somewhere: every topic a template names is registered
 * ({@code help-topics.properties}), and every registered topic has its section in the help's sources
 * (resource/doc), with the topic id as the section's anchor.
 */
class HelpTopicsTest {

    private static final Path TEMPLATES = Path.of("src/main/resources/META-INF/resources");
    private static final Path DOC = Path.of("../resource/doc");
    /** The sites of a private part (scripts/build-doc-site.sh), where the tree has one. */
    private static final Path PRIVATE_SITES = Path.of("src/ticketing/doc/sites");
    // a help link with a literal topic, or the topic a page hands to a shared template (ui:param helpTopic)
    private static final Pattern HELP_LINK = Pattern.compile(
            "<colibri:helpLink\\b[^>]*\\btopic=\"([^\"#]*)\"|<ui:param name=\"helpTopic\" value=\"([^\"#]*)\"");

    @Test
    void templatesOnlyNameRegisteredTopics() throws IOException {
        Properties pages = HelpTopics.load();
        Set<String> unknown = new TreeSet<>();
        List<Path> templates;
        try (Stream<Path> files = Files.walk(TEMPLATES)) {
            templates = files.filter(p -> p.toString().endsWith(".xhtml")).toList();
        }
        int links = 0;
        for (Path template : templates) {
            Matcher matcher = HELP_LINK.matcher(Files.readString(template));
            while (matcher.find()) {
                links++;
                String topic = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
                if (!pages.containsKey(topic)) {
                    unknown.add(topic + " (" + TEMPLATES.relativize(template) + ")");
                }
            }
        }
        assertTrue(links > 0, "no help link found: the pattern no longer matches the templates");
        assertTrue(unknown.isEmpty(), "help topics missing in " + HelpTopics.RESOURCE + ": " + unknown);
    }

    @Test
    void everyTopicHasItsSection() throws IOException {
        Properties pages = HelpTopics.load();
        assertFalse(pages.isEmpty());
        Set<String> missing = new TreeSet<>();
        for (String topic : pages.stringPropertyNames()) {
            String page = pages.getProperty(topic);
            String md = page.replaceFirst("\\.html$", ".md");
            Path source = Files.isRegularFile(DOC.resolve(md)) ? DOC.resolve(md) : PRIVATE_SITES.resolve(md);
            if (!Files.isRegularFile(source) || !Files.readString(source).contains("{#" + topic + "}")) {
                missing.add(topic + " (" + source + ")");
            }
        }
        assertTrue(missing.isEmpty(), "help sections missing, expected a heading with {#topic}: " + missing);
    }

    @Test
    void addressOfATopic() {
        HelpTopics topics = new HelpTopics();
        assertEquals("/docs/kjub-help/view.html#drillthrough", topics.url("drillthrough"));
        assertEquals("/docs/index.html", topics.url("no-such-topic"));
        assertEquals("/docs/index.html", topics.url(null));
    }
}
