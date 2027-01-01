package com.proclos.colibriweb.olap;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;

/**
 * Repairs a stored view layout in its present format (resource/doc-internal/plans/view-layout-storage.md, phase 1). Every
 * change keeps what {@link DynamicDimension#initFromConfig} makes of the layout:
 * <ul>
 * <li><b>{@code dynId}</b>: an id that is not one of the dynamic elements the view can use (its own and the dimension's
 * global ones) is replaced by the id of the one element of the entry's tree name, or dropped when there is none or
 * more than one. The loader resolves by name first and uses the id only when the name fails, so a valid id there only
 * helps.</li>
 * <li><b>{@code <expansion>}</b>: the loader keys expansions by element name and keeps the last of a name, matched
 * exactly against the last segment of an entry's path. So only that last one stays, and only when it holds paths and
 * an entry of that name exists: the others (empty, earlier duplicates, case-mismatched, orphaned) are ignored by the
 * loader.</li>
 * <li><b>{@code active}</b>: the loader keeps the last entry marked active; the earlier marks go.</li>
 * </ul>
 * Idempotent. Sort keys are left alone: converting the old forms needs the OLAP dimensions (phase 2).
 */
public final class LayoutRepair {

    /** The dynamic elements one layout can use: the view's own and the global ones of the dimensions of its connection. */
    public interface DynamicElements {
        /** Whether {@code id} is one of them in {@code dimension}. */
        boolean usable(String dimension, long id);

        /** The ids of those in {@code dimension} whose tree name (prefix + name) is {@code treeName}, compared in NFC. */
        List<Long> byTreeName(String dimension, String treeName);
    }

    /** What a repair changed. */
    public static final class Result {
        public int dynIdsRewritten;
        public int dynIdsDropped;
        public int expansionsRemoved;
        public int activeMarksRemoved;

        public boolean changed() {
            return dynIdsRewritten + dynIdsDropped + expansionsRemoved + activeMarksRemoved > 0;
        }

        public void add(Result other) {
            dynIdsRewritten += other.dynIdsRewritten;
            dynIdsDropped += other.dynIdsDropped;
            expansionsRemoved += other.expansionsRemoved;
            activeMarksRemoved += other.activeMarksRemoved;
        }

        @Override
        public String toString() {
            return dynIdsRewritten + " dynIds rewritten, " + dynIdsDropped + " dropped, " + expansionsRemoved + " expansions removed, "
                    + activeMarksRemoved + " active marks removed";
        }
    }

    private LayoutRepair() {
    }

    /** NFC: the view-local prefix U+0387 and U+00B7 compare equal. */
    public static String normalized(String name) {
        return name == null ? null : Normalizer.normalize(name, Normalizer.Form.NFC);
    }

    /** The element name an entry stands for, as the loader reads it: the last segment of its path. */
    static String elementName(Element entry) {
        String[] path = PaloLibUtil.stringPathToStringArray(entry.getText());
        return path.length == 0 ? "" : path[path.length - 1];
    }

    /** Repairs every dimension of the layout in place. {@code elements} null: dynIds are left as they are. */
    public static Result repair(Element layout, DynamicElements elements) {
        Result result = new Result();
        List<Element> dimensions = new ArrayList<>();
        layout.getDescendants(new org.jdom2.filter.ElementFilter("dimension")).forEach(dimensions::add);
        for (Element d : dimensions) {
            repairDimension(d, elements, result);
        }
        return result;
    }

    private static void repairDimension(Element d, DynamicElements elements, Result result) {
        String dimension = d.getAttributeValue("name");
        List<Element> entries = d.getChildren("e");
        Set<String> names = new HashSet<>();
        Element lastActive = null;
        for (Element e : entries) {
            names.add(elementName(e));
            if ("true".equalsIgnoreCase(e.getAttributeValue("active", "false"))) {
                lastActive = e;
            }
            if (elements != null && dimension != null) {
                repairDynId(e, dimension, elements, result);
            }
        }
        for (Element e : entries) {
            if (e != lastActive && e.getAttribute("active") != null) {
                if ("true".equalsIgnoreCase(e.getAttributeValue("active"))) {
                    result.activeMarksRemoved++;
                }
                e.removeAttribute("active");
            }
        }
        for (Element expansions : d.getChildren("expansions")) {
            Map<String, Element> lastOfName = new HashMap<>();
            for (Element x : expansions.getChildren("expansion")) {
                lastOfName.put(x.getAttributeValue("name"), x);
            }
            Map<Element, Boolean> keep = new IdentityHashMap<>();
            for (Map.Entry<String, Element> m : lastOfName.entrySet()) {
                if (names.contains(m.getKey()) && !m.getValue().getChildren("paths").isEmpty()) {
                    keep.put(m.getValue(), true);
                }
            }
            // rebuilt in one pass: removing one by one is quadratic (stage holds layouts with 100,000 expansions), and so is
            // getChildren().clear(), which removes through the filtered list one at a time (M41 ran past the transaction
            // timeout on one layout); removeContent() empties the element at once
            List<Element> kept = new ArrayList<>();
            boolean removed = false;
            for (Element c : expansions.getChildren()) {
                if (!"expansion".equals(c.getName()) || keep.containsKey(c)) {
                    kept.add(c);
                } else {
                    result.expansionsRemoved++;
                    removed = true;
                }
            }
            if (removed) {
                expansions.removeContent();
                expansions.addContent(kept);
            }
        }
    }

    private static void repairDynId(Element e, String dimension, DynamicElements elements, Result result) {
        String dynId = e.getAttributeValue("dynId");
        if (dynId == null) {
            return;
        }
        try {
            if (elements.usable(dimension, Long.parseLong(dynId.trim()))) {
                return;
            }
        } catch (NumberFormatException ignored) {
            // not an id: by name
        }
        List<Long> found = elements.byTreeName(dimension, normalized(elementName(e)));
        if (found.size() == 1) {
            e.setAttribute("dynId", String.valueOf(found.get(0)));
            result.dynIdsRewritten++;
        } else {
            e.removeAttribute("dynId");
            result.dynIdsDropped++;
        }
    }
}
