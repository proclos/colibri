package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

/**
 * Converts one stored layout to version 2 (resource/doc-internal/plans/view-layout-storage.md §5.2), given the
 * dimensions it uses as they are now:
 * <ol>
 * <li>an entry whose element name no longer resolves but whose {@code dynId} does gets the element's current tree
 * name (in every path of that dimension);</li>
 * <li>the {@code dynId}s go: the tree name with its prefix is the reference;</li>
 * <li>each dimension is compressed ({@link LayoutOpenings#compress}, which keeps a dimension as it is unless it loads to
 * the same entries);</li>
 * <li>{@code <view layout="2">}.</li>
 * </ol>
 * A layout with a dimension that can't be loaded stays as it is (its names can't be checked).
 */
public final class LayoutConversion {

    public static final String VERSION = "2";

    /** A layout dimension as it is now. */
    public interface Dim {
        LayoutOpenings.Tree tree();

        /** Whether the loader finds an element of this name (an OLAP element or a dynamic element's tree name). */
        boolean resolves(String elementName);

        /** The current tree name of the dynamic element with this id, null if the view can't use one of that id. */
        String treeNameOf(long dynId);
    }

    /** The layout's dimensions by name; null for one that can't be loaded. */
    public interface Dims {
        Dim of(String dimension) throws Exception;

        /** Whether the View's cube has the dimension: the loader skips one it hasn't, so it holds no position on its axis. */
        default boolean inCube(String dimension) {
            return true;
        }
    }

    /** What a conversion did. */
    public static final class Outcome {
        public boolean changed;
        public String keptBecause;
        public int namesFixed;
        public int dynIdsDropped;
        public int dimensionsOpened;
        /** Selected elements that no longer resolve, as "dimension: path" (§5.4: reported, removed only on request). */
        public List<String> unresolved = new ArrayList<>();
        /** Entries and openings never shown, removed (see {@link #dropNeverShown}), as "dimension: path". */
        public List<String> neverShown = new ArrayList<>();

        @Override
        public String toString() {
            return keptBecause != null ? "kept: " + keptBecause
                    : (changed ? "converted" : "unchanged") + " (" + dimensionsOpened + " dimensions with open expansions, " + namesFixed + " names fixed, "
                            + dynIdsDropped + " dynIds dropped)";
        }
    }

    private LayoutConversion() {
    }

    static List<Element> layoutDimensions(Element view) {
        List<Element> result = new ArrayList<>();
        for (String section : List.of("filters", "passive", "columns", "rows")) {
            Element s = view.getChild(section);
            if (s != null) {
                result.addAll(s.getChildren("dimension"));
            }
        }
        return result;
    }

    /** Converts {@code view} in place. */
    public static Outcome convert(Element view, Dims dims) throws Exception {
        Outcome outcome = new Outcome();
        List<Element> dimensions = layoutDimensions(view);
        List<Dim> loaded = new ArrayList<>();
        for (Element d : dimensions) {
            Dim dim = dims.of(d.getAttributeValue("name"));
            if (dim == null) {
                outcome.keptBecause = "dimension " + d.getAttributeValue("name") + " can't be loaded";
                return outcome;
            }
            loaded.add(dim);
        }
        XMLOutputter compact = new XMLOutputter(Format.getCompactFormat());
        String before = compact.outputString(view);
        dropNeverShown(view, dims, outcome.neverShown);
        for (int i = 0; i < dimensions.size(); i++) {
            Element d = dimensions.get(i);
            Dim dim = loaded.get(i);
            fixNames(d, dim, outcome);
            for (Element e : d.getChildren("e")) {
                if (!dim.resolves(LayoutRepair.elementName(e))) {
                    outcome.unresolved.add(d.getAttributeValue("name") + ": " + e.getText());
                }
            }
            if (LayoutOpenings.compress(d, dim.tree())) {
                outcome.dimensionsOpened++;
            }
        }
        view.setAttribute("layout", VERSION);
        outcome.changed = !before.equals(compact.outputString(view));
        return outcome;
    }

    /**
     * Removes what the grid never shows (2026-11-22): in the second and further dimension of the rows or the
     * columns, an entry whose sections all have another length than the number of dimensions in front of it (a section
     * is made of their paths), and the opening of an open entry whose children have only such sections. They are
     * leftovers of rearranged dimensions from before 2026-11-22, whose sections were not carried over (stage: 25 layouts,
     * 4,725 entries, view 763 alone 3,832). The positions count the dimensions the loader keeps (those of the cube).
     * Removing them changes nothing a View shows.
     */
    static void dropNeverShown(Element view, Dims dims, List<String> removed) {
        boolean any = false;
        for (String axis : List.of("rows", "columns")) {
            Element holder = view.getChild(axis);
            if (holder == null) {
                continue;
            }
            int position = 0;
            for (Element d : holder.getChildren("dimension")) {
                if (!dims.inCube(d.getAttributeValue("name"))) {
                    continue;
                }
                int inFront = position++;
                if (inFront == 0) {
                    continue; // the first dimension ignores sections
                }
                java.util.Map<String, java.util.Set<List<String>>> own = LayoutOpenings.sections(d, "expansion", "name");
                java.util.Map<String, java.util.Set<List<String>>> opened = LayoutOpenings.sections(d, LayoutOpenings.OPEN, "path");
                for (Element e : new ArrayList<>(d.getChildren("e"))) {
                    java.util.Set<List<String>> bp = own.get(LayoutRepair.elementName(e));
                    if (bp != null && !bp.isEmpty() && bp.stream().noneMatch(sec -> sec.size() == inFront)) {
                        d.removeContent(e);
                        removed.add(d.getAttributeValue("name") + ": " + e.getText());
                        any = true;
                        continue;
                    }
                    java.util.Set<List<String>> os = e.getAttribute(LayoutOpenings.OPEN) != null ? opened.get(e.getText()) : null;
                    if (os != null && !os.isEmpty() && os.stream().noneMatch(sec -> sec.size() == inFront)) {
                        e.removeAttribute(LayoutOpenings.OPEN);
                        Element exps = d.getChild("expansions");
                        if (exps != null) {
                            exps.getChildren(LayoutOpenings.OPEN).removeIf(o -> e.getText().equals(o.getAttributeValue("path")));
                        }
                        removed.add(d.getAttributeValue("name") + ": " + e.getText() + " (its opening)");
                        any = true;
                    }
                }
            }
        }
        if (any) {
            LayoutRepair.repair(view, null); // the expansions of removed entries go with them
        }
    }

    /**
     * Removes the selected elements that no longer resolve (§5.4, on request); the expansions left without an entry
     * go with them ({@link LayoutRepair}). Returns what was removed, as "dimension: path"; a layout with a dimension
     * that can't be loaded is left alone (null).
     */
    public static List<String> removeUnresolved(Element view, Dims dims) throws Exception {
        List<String> removed = new ArrayList<>();
        for (Element d : layoutDimensions(view)) {
            String name = d.getAttributeValue("name");
            if (!dims.inCube(name)) { // the loader skips it: its cube no longer has it
                Element section = d.getParentElement();
                section.removeContent(d);
                removed.add("dimension " + name + " (" + section.getName() + "): not in the cube");
            }
        }
        for (Element d : layoutDimensions(view)) {
            Dim dim = dims.of(d.getAttributeValue("name"));
            if (dim == null) {
                return null;
            }
            List<Element> drop = new ArrayList<>();
            for (Element e : d.getChildren("e")) {
                if (!dim.resolves(LayoutRepair.elementName(e))) {
                    drop.add(e);
                    removed.add(d.getAttributeValue("name") + ": " + e.getText());
                }
            }
            drop.forEach(d::removeContent);
        }
        if (!removed.isEmpty()) {
            LayoutRepair.repair(view, null);
        }
        return removed;
    }

    private static void fixNames(Element d, Dim dim, Outcome outcome) {
        for (Element e : new ArrayList<>(d.getChildren("e"))) {
            String dynId = e.getAttributeValue("dynId");
            if (dynId == null) {
                continue;
            }
            e.removeAttribute("dynId");
            outcome.dynIdsDropped++;
            String old = LayoutRepair.elementName(e);
            if (dim.resolves(old)) {
                continue;
            }
            String current;
            try {
                current = dim.treeNameOf(Long.parseLong(dynId.trim()));
            } catch (NumberFormatException ex) {
                continue;
            }
            if (current == null || current.equals(old)) {
                continue;
            }
            renameSegment(d, old, current);
            outcome.namesFixed++;
        }
    }

    /** Renames the path segment {@code old} in every entry, expansion name and open path of the dimension. */
    static void renameSegment(Element d, String old, String current) {
        for (Element e : d.getChildren("e")) {
            String[] path = PaloLibUtil.stringPathToStringArray(e.getText());
            boolean hit = false;
            for (int k = 0; k < path.length; k++) {
                if (path[k].equals(old)) {
                    path[k] = current;
                    hit = true;
                }
            }
            if (hit) {
                e.setText(PaloLibUtil.pathArrayToString(path));
            }
        }
        Element exps = d.getChild("expansions");
        if (exps != null) {
            for (Element x : exps.getChildren()) {
                if (old.equals(x.getAttributeValue("name"))) {
                    x.setAttribute("name", current);
                }
                String p = x.getAttributeValue("path");
                if (p != null) {
                    String[] path = PaloLibUtil.stringPathToStringArray(p);
                    for (int k = 0; k < path.length; k++) {
                        if (path[k].equals(old)) {
                            path[k] = current;
                        }
                    }
                    x.setAttribute("path", PaloLibUtil.pathArrayToString(path));
                }
            }
        }
    }
}
