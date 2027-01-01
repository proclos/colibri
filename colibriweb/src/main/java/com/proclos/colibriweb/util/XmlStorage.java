package com.proclos.colibriweb.util;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.xml.parsers.SAXParserFactory;

import org.jdom2.Element;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Checks and explanations around colibri's XML columns ({@code component.xml_native}, PostgreSQL type {@code xml}): a
 * value the database refuses used to surface as its bare "invalid XML content", with nothing naming the component
 * (resource/doc-internal/plans/improvements-after-stage-merge.md 1.3).
 */
public final class XmlStorage {

    private XmlStorage() {
    }

    /** A value PostgreSQL would refuse (not a single well-formed document): fails naming the component, line and reason. */
    public static void requireDocument(String xml, String component) {
        if (xml == null || xml.isEmpty()) {
            return;
        }
        try {
            // a factory per call (they aren't thread-safe); no DOCTYPE, which reading it back refuses too (XMLUtil.saxBuilder)
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.newSAXParser().parse(new InputSource(new StringReader(xml)), new DefaultHandler());
        } catch (SAXParseException e) {
            throw new IllegalStateException(component + " cannot be stored: its XML is not a well-formed document (line " + e.getLineNumber() + ": "
                    + e.getMessage() + ")", e);
        } catch (Exception e) {
            throw new IllegalStateException(component + " cannot be stored: its XML cannot be read (" + e.getMessage() + ")", e);
        }
    }

    /** The largest components of a project file, as "scope.name (size)", largest first. */
    public static List<String> largestComponents(Element project, int count) {
        record Sized(String name, long chars) {
        }
        List<Sized> all = new ArrayList<>();
        for (Element section : project.getChildren()) {
            for (Element c : section.getChildren()) {
                if (c.getAttributeValue("name") != null) {
                    long chars = new org.jdom2.output.XMLOutputter().outputString(c).length();
                    all.add(new Sized(section.getName() + "." + c.getAttributeValue("name"), chars));
                }
            }
        }
        return all.stream().sorted(Comparator.comparingLong(Sized::chars).reversed()).limit(count)
                .map(s -> s.name() + " (" + String.format(java.util.Locale.ROOT, "%.1f", s.chars() / 1_000_000.0) + " MB)").toList();
    }

    /**
     * For an exception whose cause is PostgreSQL's "invalid XML content": a message saying what was refused and what to
     * do; null for any other exception.
     */
    public static String explain(Throwable e, String what, List<String> largest) {
        String dbMessage = null;
        for (Throwable t = e; t != null && dbMessage == null; t = t.getCause() == t ? null : t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains("invalid XML content")) {
                dbMessage = t.getMessage();
            }
        }
        if (dbMessage == null) {
            return null;
        }
        String first = dbMessage.lines().findFirst().orElse(dbMessage).trim();
        return "The database refused the XML of a component of " + what + " (" + first + "). Every component was checked as a well-formed document "
                + "before saving, so the likely cause is PostgreSQL's parser limit for values past 10 MB under xmloption = content: set "
                + "ALTER DATABASE <db> SET xmloption = document (resource/doc/deployment.md §7)."
                + (largest != null && !largest.isEmpty() ? " Largest components: " + String.join(", ", largest) + "." : "");
    }
}
