package com.proclos.colibriweb.olap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;

/**
 * Open expansions in a stored layout dimension (layout version 2, resource/doc-internal/plans/view-layout-storage.md
 * §5.2). An entry {@code <e open="children">path</e>} stands for itself followed by the element's current children,
 * which the loader generates; their block path is stored once, in {@code <expansions><open path="…">}. Version 1
 * stored every child as an entry of its own, a snapshot of the grid.
 * <p>
 * {@link #items} is what the loader builds from a dimension (both versions): entries in order, each with its block
 * path and whether it is the active one. {@link #compress} turns the snapshot children back into open entries where
 * they are exactly the element's current children, and keeps the result only if it gives the same items.
 */
public final class LayoutOpenings {

    public static final String OPEN = "open";
    public static final String CHILDREN = "children";

    /** The current children an entry would open to. */
    public interface Tree {
        /**
         * The names of the element's children at {@code path} (an entry's text) as the editor expands them: in order, at
         * most {@code maxChildNodes}; empty when the element is unknown, has none or must not open (a RESTRICTED dynamic
         * element).
         */
        List<String> children(String path);
    }

    /** One entry as the loader builds it. */
    public record Item(String path, Set<List<String>> blockPath, boolean active) {
    }

    private LayoutOpenings() {
    }

    static String childPath(String path, String child) {
        return path + PaloLibUtil.getPathSeparator() + child;
    }

    static Map<String, Set<List<String>>> sections(Element dimension, String tag, String key) {
        Map<String, Set<List<String>>> result = new HashMap<>();
        Element exps = dimension.getChild("expansions"); // the loader reads the first only
        if (exps != null) {
            for (Element x : exps.getChildren(tag)) {
                Set<List<String>> set = new HashSet<>();
                for (Element paths : x.getChildren("paths")) {
                    List<String> l = new ArrayList<>();
                    for (Element p : paths.getChildren("p")) {
                        l.add(p.getText());
                    }
                    set.add(l); // once filled, as DynamicDimension.initFromConfig since 2026-11-22
                }
                result.put(x.getAttributeValue(key), set); // the last of a key wins, as in the loader
            }
        }
        return result;
    }

    /** The items the loader builds from {@code dimension}; {@code tree} opens the open entries. */
    public static List<Item> items(Element dimension, Tree tree) {
        Map<String, Set<List<String>>> own = sections(dimension, "expansion", "name");
        Map<String, Set<List<String>>> opened = sections(dimension, OPEN, "path");
        List<Element> entries = new ArrayList<>(dimension.getChildren("e")); // JDOM's filtered list is O(n) per get
        int lastActive = -1;
        Map<String, Deque<Integer>> byPath = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            Element e = entries.get(i);
            if ("true".equalsIgnoreCase(e.getAttributeValue("active", "false"))) {
                lastActive = i;
            }
            byPath.computeIfAbsent(e.getText(), k -> new ArrayDeque<>()).add(i);
        }
        boolean[] consumed = new boolean[entries.size()];
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (!consumed[i]) {
                visit(i, entries, consumed, byPath, own, opened, lastActive, tree, out);
            }
        }
        return out;
    }

    private static void visit(int i, List<Element> entries, boolean[] consumed, Map<String, Deque<Integer>> byPath, Map<String, Set<List<String>>> own,
            Map<String, Set<List<String>>> opened, int lastActive, Tree tree, List<Item> out) {
        consumed[i] = true;
        Element e = entries.get(i);
        String path = e.getText();
        Set<List<String>> bp = own.get(LayoutRepair.elementName(e));
        out.add(new Item(path, bp != null ? bp : Set.of(), i == lastActive));
        if (!CHILDREN.equals(e.getAttributeValue(OPEN)) || tree == null) {
            return;
        }
        Set<List<String>> sections = opened.getOrDefault(path, Set.of());
        for (String child : tree.children(path)) {
            String cp = childPath(path, child);
            Integer stored = null;
            Deque<Integer> q = byPath.get(cp);
            if (q != null) {
                for (Integer k : q) {
                    if (!consumed[k] && k > i) {
                        stored = k;
                        break;
                    }
                }
            }
            if (stored != null) {
                visit(stored, entries, consumed, byPath, own, opened, lastActive, tree, out);
            } else {
                out.add(new Item(cp, sections, false));
            }
        }
    }

    /** A node of the compressed form: an item stored as an entry, or generated by its parent's opening. */
    private record Node(Item item, Element source, boolean open, Set<List<String>> childSections, List<Node> stored, int next) {
    }

    /**
     * Compresses {@code dimension} in place: snapshot children that are exactly the element's current children (in
     * order, after it, with one block path) are left out and the element marked open. Kept only if the result loads to
     * the same items; returns whether the dimension changed. Entries keep their attributes; {@code dynId}s are dropped
     * by the caller.
     */
    public static boolean compress(Element dimension, Tree tree) {
        List<Item> before = items(dimension, tree);
        // the item list is the input; each item's source element (for its attributes): the entries in visiting order
        List<Element> sources = sourcesInOrder(dimension, tree, before.size());
        List<Node> roots = new ArrayList<>();
        int i = 0;
        while (i < before.size()) {
            Node n = node(i, before, sources, tree);
            roots.add(n);
            i = n.next();
        }
        boolean anyOpen = roots.stream().anyMatch(LayoutOpenings::hasOpen);
        if (!anyOpen) {
            return false;
        }
        Element candidate = dimension.clone();
        write(candidate, roots);
        if (!before.equals(items(candidate, tree))) {
            return false; // order, block paths or names the loader would read differently: keep the snapshot
        }
        org.jdom2.output.XMLOutputter compact = new org.jdom2.output.XMLOutputter(org.jdom2.output.Format.getCompactFormat());
        if (compact.outputString(candidate).equals(compact.outputString(dimension))) {
            return false; // already in this form
        }
        dimension.removeContent();
        dimension.addContent(candidate.removeContent());
        return true;
    }

    private static boolean hasOpen(Node n) {
        return n.open() || n.stored().stream().anyMatch(LayoutOpenings::hasOpen);
    }

    /** The {@code <e>} each item comes from (null for one generated by an opening). */
    private static List<Element> sourcesInOrder(Element dimension, Tree tree, int size) {
        // items() visits stored entries in an order of its own when the input already has openings; rebuild it
        List<Element> entries = new ArrayList<>(dimension.getChildren("e"));
        boolean anyOpen = entries.stream().anyMatch(e -> e.getAttribute(OPEN) != null);
        if (!anyOpen) {
            return entries;
        }
        List<Element> result = new ArrayList<>(size);
        Map<String, Deque<Integer>> byPath = new HashMap<>();
        for (int k = 0; k < entries.size(); k++) {
            byPath.computeIfAbsent(entries.get(k).getText(), x -> new ArrayDeque<>()).add(k);
        }
        boolean[] consumed = new boolean[entries.size()];
        for (int k = 0; k < entries.size(); k++) {
            if (!consumed[k]) {
                sourceVisit(k, entries, consumed, byPath, tree, result);
            }
        }
        return result;
    }

    private static void sourceVisit(int i, List<Element> entries, boolean[] consumed, Map<String, Deque<Integer>> byPath, Tree tree, List<Element> out) {
        consumed[i] = true;
        Element e = entries.get(i);
        out.add(e);
        if (!CHILDREN.equals(e.getAttributeValue(OPEN))) {
            return;
        }
        for (String child : tree.children(e.getText())) {
            String cp = childPath(e.getText(), child);
            Integer stored = null;
            Deque<Integer> q = byPath.get(cp);
            if (q != null) {
                for (Integer k : q) {
                    if (!consumed[k] && k > i) {
                        stored = k;
                        break;
                    }
                }
            }
            if (stored != null) {
                sourceVisit(stored, entries, consumed, byPath, tree, out);
            } else {
                out.add(null);
            }
        }
    }

    private static Node node(int i, List<Item> items, List<Element> sources, Tree tree) {
        Item item = items.get(i);
        List<String> children = tree.children(item.path());
        if (!children.isEmpty()) {
            int k = i + 1;
            Set<List<String>> sections = null;
            List<Node> stored = new ArrayList<>();
            boolean ok = true;
            for (String child : children) {
                if (k >= items.size() || !items.get(k).path().equals(childPath(item.path(), child))) {
                    ok = false;
                    break;
                }
                if (sections == null) {
                    sections = items.get(k).blockPath();
                } else if (!sections.equals(items.get(k).blockPath())) {
                    ok = false;
                    break;
                }
                Node c = node(k, items, sources, tree);
                if (c.open() || c.item().active()) {
                    stored.add(c); // generated otherwise
                }
                k = c.next();
            }
            if (ok) {
                return new Node(item, sources.get(i), true, sections, stored, k);
            }
        }
        return new Node(item, sources.get(i), false, null, List.of(), i + 1);
    }

    /** Rewrites the entries and expansions of {@code dimension} from {@code roots}; other children stay. */
    private static void write(Element dimension, List<Node> roots) {
        List<Node> flat = new ArrayList<>();
        for (Node n : roots) {
            flatten(n, flat);
        }
        // own block paths by name, the last stored entry of a name winning (as the loader reads them)
        Map<String, Set<List<String>>> own = new LinkedHashMap<>();
        Map<String, Set<List<String>>> opened = new LinkedHashMap<>();
        List<Element> es = new ArrayList<>();
        for (Node n : flat) {
            Element e = n.source() != null ? n.source().clone() : new Element("e");
            e.setText(n.item().path());
            e.removeAttribute(OPEN);
            e.removeAttribute("active");
            if (n.item().active()) {
                e.setAttribute("active", "true");
            }
            if (n.open()) {
                e.setAttribute(OPEN, CHILDREN);
                if (!n.childSections().isEmpty()) {
                    opened.put(n.item().path(), n.childSections());
                }
            }
            es.add(e);
            String name = LayoutRepair.elementName(e);
            own.remove(name); // re-inserted last: the loader keeps the last of a name
            own.put(name, n.item().blockPath());
        }
        List<org.jdom2.Content> rest = new ArrayList<>();
        int firstEntry = -1;
        for (org.jdom2.Content c : new ArrayList<>(dimension.getContent())) {
            if (c instanceof Element el && ("e".equals(el.getName()) || "expansions".equals(el.getName()))) {
                if (firstEntry < 0) {
                    firstEntry = rest.size();
                }
                continue;
            }
            if (c instanceof Element) {
                rest.add(c.clone());
            }
        }
        Element expansions = new Element("expansions");
        for (Map.Entry<String, Set<List<String>>> m : own.entrySet()) {
            if (!m.getValue().isEmpty()) {
                expansions.addContent(section("expansion", "name", m.getKey(), m.getValue()));
            }
        }
        for (Map.Entry<String, Set<List<String>>> m : opened.entrySet()) {
            expansions.addContent(section(OPEN, "path", m.getKey(), m.getValue()));
        }
        dimension.removeContent();
        int at = firstEntry < 0 ? 0 : firstEntry;
        for (int k = 0; k < rest.size(); k++) {
            if (k == at) {
                es.forEach(dimension::addContent);
                dimension.addContent(expansions);
            }
            dimension.addContent(rest.get(k));
        }
        if (at >= rest.size()) {
            es.forEach(dimension::addContent);
            dimension.addContent(expansions);
        }
    }

    private static Element section(String tag, String key, String value, Set<List<String>> paths) {
        Element x = new Element(tag).setAttribute(key, value);
        // a stable order (Set order differs from run to run), the empty section last (so that a build from before
        // 2026-11-22, whose loader dropped every section after an empty one, still reads the others)
        List<List<String>> sorted = new ArrayList<>(paths);
        sorted.sort((a, b) -> a.isEmpty() != b.isEmpty() ? (a.isEmpty() ? 1 : -1) : String.join("\u0001", a).compareTo(String.join("\u0001", b)));
        for (List<String> section : sorted) {
            Element pe = new Element("paths");
            for (String p : section) {
                pe.addContent(new Element("p").setText(p));
            }
            x.addContent(pe);
        }
        return x;
    }

    private static void flatten(Node n, List<Node> out) {
        out.add(n);
        for (Node c : n.stored()) {
            flatten(c, out);
        }
    }
}
