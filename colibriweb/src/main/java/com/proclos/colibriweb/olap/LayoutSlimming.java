package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;

/**
 * the rule of 2026-10-19 for stored view layouts (resource/doc-internal/plans/improvements-after-stage-merge.md 1.1,
 * 1.2): in each dimension, the entries below a top-level dynamic element that opens by itself are left out, with their
 * expansions; real selections next to them stay. "Opens by itself" for storage: levelOpen > 0, invisible, or
 * expansion FORCED; not RESTRICTED (2026-10-23), although the runtime opens that too
 * ({@link DynamicDimension#getExpandedSelection}). The runtime generates those children anyway, so the stored ones only
 * cost size, memory and load time (2.8 million entries in a large production project).
 */
public final class LayoutSlimming {

    /** The prefixes a dynamic element's name carries in a stored layout. */
    public static final String DOTS = "··*";

    /** Decides for a top-level dynamic element entry (an {@code <e>} without a path) whether it opens by itself. */
    public interface Rule {
        boolean opensItself(String dimension, Element entry);
    }

    private LayoutSlimming() {
    }

    /** Whether a dynamic element opens by itself in the storage sense (see the class). */
    public static boolean opensItself(Integer levelOpen, Boolean visible, String expansion) {
        return (levelOpen != null && levelOpen > 0) || Boolean.FALSE.equals(visible) || "FORCED".equals(expansion);
    }

    /** A dynamic element's name as stored in an entry, without its prefix. */
    public static String dynamicName(String entryText) {
        int i = 0;
        while (i < entryText.length() && DOTS.indexOf(entryText.charAt(i)) >= 0) {
            i++;
        }
        return entryText.substring(i);
    }

    /** Slims every dimension of the layout; returns the number of entries removed. */
    public static int slim(Element layout, Rule rule) {
        int removed = 0;
        List<Element> dimensions = new ArrayList<>(); // collected first: slimming changes the tree the iterator walks
        layout.getDescendants(new org.jdom2.filter.ElementFilter("dimension")).forEach(dimensions::add);
        for (Element d : dimensions) {
            removed += slimDimension(d, rule);
        }
        return removed;
    }

    private static int slimDimension(Element d, Rule rule) {
        List<Element> entries = d.getChildren("e");
        List<String> roots = new ArrayList<>();
        for (Element e : entries) {
            String text = e.getTextTrim();
            boolean dynamic = e.getAttribute("dynId") != null || (!text.isEmpty() && DOTS.indexOf(text.charAt(0)) >= 0);
            if (dynamic && text.indexOf('\\') < 0 && rule.opensItself(d.getAttributeValue("name"), e)) {
                roots.add(text + "\\");
            }
        }
        if (roots.isEmpty()) {
            return 0;
        }
        Map<Element, Boolean> drop = new IdentityHashMap<>();
        Set<String> kept = new HashSet<>();
        Set<String> dropped = new HashSet<>();
        for (Element e : entries) {
            String text = e.getTextTrim();
            if (roots.stream().anyMatch(text::startsWith)) {
                drop.put(e, true);
                dropped.add(text.substring(text.lastIndexOf('\\') + 1));
            } else {
                kept.add(text.substring(text.lastIndexOf('\\') + 1));
            }
        }
        if (drop.isEmpty()) {
            return 0;
        }
        dropped.removeAll(kept);
        // rebuilt in one pass: removing one by one is quadratic, and production's dimensions held 145,000 entries
        List<Element> keep = new ArrayList<>();
        for (Element c : d.getChildren()) {
            if (!drop.containsKey(c)) {
                keep.add(c);
            }
        }
        d.getChildren().clear(); // detaches them
        d.addContent(keep);
        Element expansions = d.getChild("expansions");
        if (expansions != null) {
            List<Element> keepExpansions = new ArrayList<>();
            for (Element x : expansions.getChildren()) {
                if (!"expansion".equals(x.getName()) || !dropped.contains(x.getAttributeValue("name"))) {
                    keepExpansions.add(x);
                }
            }
            expansions.getChildren().clear();
            expansions.addContent(keepExpansions);
        }
        return drop.size();
    }
}
