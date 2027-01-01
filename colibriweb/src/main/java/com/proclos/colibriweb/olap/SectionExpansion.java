package com.proclos.colibriweb.olap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.proclos.joc.IElement;

/**
 * Opening and closing elements in a dimension's selection, with sections (ElementWrapper's block path). A section is
 * the list of paths of the dimensions in front on the same axis; an element's set of sections says where it is shown,
 * an empty set "everywhere" (OlapUtil's grid; the first dimension ignores sections). Index-free: the selection is
 * rebuilt, so that a partly present set of children or an element listed twice can't misplace anything (the former
 * index bookkeeping in LayoutDetail did, 2026-11-22).
 */
public final class SectionExpansion {

    private SectionExpansion() {
    }

    static String path(ElementWrapper w) {
        return w.getStringPath();
    }

    static boolean below(String path, String ancestor) {
        return path.length() > ancestor.length() + 1 && path.startsWith(ancestor) && path.charAt(ancestor.length()) == PaloLibUtil.getPathSeparator();
    }

    /**
     * Opens {@code parent} (an element of {@code selection}) in {@code section} (null: everywhere). Its children come
     * right after it, in their order; one already in the selection keeps its wrapper and moves there with the elements
     * below it. A child that is shown everywhere stays so (opening in one section must not hide it in the others).
     * Returns the new selection.
     */
    public static List<ElementWrapper> open(List<ElementWrapper> selection, ElementWrapper parent, List<IElement> children, List<String> section) {
        String pp = path(parent);
        // the children present, each with the elements below it that follow it
        Map<String, List<ElementWrapper>> present = new LinkedHashMap<>();
        Map<ElementWrapper, Boolean> moved = new IdentityHashMap<>();
        for (int i = 0; i < selection.size(); i++) {
            ElementWrapper w = selection.get(i);
            if (w != parent && pp.equals(w.getParentStringPath()) && !present.containsKey(path(w))) {
                List<ElementWrapper> block = new ArrayList<>();
                block.add(w);
                String cp = path(w);
                for (int k = i + 1; k < selection.size() && below(path(selection.get(k)), cp); k++) {
                    block.add(selection.get(k));
                }
                present.put(cp, block);
            }
        }
        List<ElementWrapper> opened = new ArrayList<>();
        for (IElement child : children) {
            String cp = PaloLibUtil.getChildPath(pp, child);
            List<ElementWrapper> block = present.get(cp);
            ElementWrapper w;
            if (block == null) {
                w = new ElementWrapper();
                w.setElement(child);
                w.setParentPath(parent.getPath());
                opened.add(w);
                if (section != null) {
                    w.getBlockPath().add(section);
                }
            } else {
                w = block.get(0);
                block.forEach(b -> moved.put(b, true));
                opened.addAll(block);
                if (section == null) {
                    w.getBlockPath().clear();
                } else if (!w.getBlockPath().isEmpty()) {
                    w.getBlockPath().add(section); // empty: shown everywhere already
                }
            }
        }
        List<ElementWrapper> result = new ArrayList<>(selection.size() + opened.size());
        boolean placed = false;
        for (ElementWrapper w : selection) {
            if (moved.containsKey(w)) {
                continue;
            }
            result.add(w);
            if (w == parent && !placed) {
                result.addAll(opened);
                placed = true;
            }
        }
        return result;
    }

    /**
     * Closes {@code parent} in {@code section}: the elements below it lose that section. One shown everywhere is then
     * shown in the other sections it appears in, {@code shownIn} (the sections the grid shows the parent in); without
     * them, or for {@code section} null or empty (the first dimension, or everywhere), the elements below go. An element
     * left with no section goes. Returns the new selection.
     */
    public static List<ElementWrapper> close(List<ElementWrapper> selection, ElementWrapper parent, List<String> section, Set<List<String>> shownIn) {
        String pp = path(parent);
        List<ElementWrapper> result = new ArrayList<>(selection.size());
        for (ElementWrapper w : selection) {
            if (w == parent || !below(path(w), pp)) {
                result.add(w);
                continue;
            }
            if (section == null || section.isEmpty()) {
                w.getBlockPath().clear();
                continue; // closed everywhere
            }
            if (w.getBlockPath().isEmpty()) {
                if (shownIn == null) {
                    continue;
                }
                w.getBlockPath().addAll(shownIn);
            }
            w.getBlockPath().remove(section);
            if (!w.getBlockPath().isEmpty()) {
                result.add(w);
            }
        }
        return result;
    }

    /** Every element of {@code tops} followed by everything below it, shown everywhere (the grid's "open all"); the tops keep their sections. */
    public static List<ElementWrapper> openAll(List<ElementWrapper> tops, Function<ElementWrapper, List<IElement>> children) {
        List<ElementWrapper> result = new ArrayList<>();
        for (ElementWrapper top : tops) {
            result.add(top);
            openBelow(top, children, result, new HashSet<>());
        }
        return result;
    }

    private static void openBelow(ElementWrapper parent, Function<ElementWrapper, List<IElement>> children, List<ElementWrapper> out, Set<String> onPath) {
        if (!onPath.add(path(parent))) {
            return; // a cycle can't be opened
        }
        for (IElement c : children.apply(parent)) {
            ElementWrapper w = new ElementWrapper();
            w.setElement(c);
            w.setParentPath(parent.getPath());
            out.add(w);
            openBelow(w, children, out, onPath);
        }
        onPath.remove(path(parent));
    }

    /** The dimensions in front of each dimension on its axis, by name: what its sections are made of. */
    public static Map<String, List<String>> outer(List<String> rows, List<String> columns) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (List<String> axis : List.of(rows, columns)) {
            List<String> before = new ArrayList<>();
            for (String d : axis) {
                result.put(d, List.copyOf(before));
                before.add(d);
            }
        }
        return result;
    }

    /**
     * After the axes changed: the sections of each dimension on an axis are made of the paths of the dimensions that
     * were in front of it ({@code from}); they are carried over to the dimensions in front now ({@code to}) by name. A
     * reordering keeps them (the paths are reordered), a dimension gone from in front drops its path; a dimension new
     * in front (or no record of where the sections were made) leaves nothing to go on: the opened elements are then
     * shown everywhere. Before 2026-11-22 the sections were kept as they were and matched no row or column any more,
     * so opened children vanished after a dimension was moved.
     */
    public static void moveSections(Map<String, List<String>> from, Map<String, List<String>> to, Map<String, ElementSelectionHandler> onAxis) {
        for (Map.Entry<String, ElementSelectionHandler> d : onAxis.entrySet()) {
            List<String> old = from.get(d.getKey());
            List<String> now = to.get(d.getKey());
            if (now == null || java.util.Objects.equals(old, now)) {
                continue;
            }
            int[] at = new int[now.size()];
            boolean known = old != null;
            for (int k = 0; known && k < now.size(); k++) {
                at[k] = old.indexOf(now.get(k));
                known = at[k] >= 0;
            }
            Map<ElementWrapper, Boolean> done = new IdentityHashMap<>();
            ElementSelectionHandler h = d.getValue();
            List<ElementWrapper> all = new ArrayList<>(h.getSelectedElementObjects());
            if (h.getExpandedSelection() != null) {
                all.addAll(h.getExpandedSelection());
            }
            for (ElementWrapper w : all) {
                if (done.put(w, true) != null || w.getBlockPath().isEmpty()) {
                    continue;
                }
                Set<List<String>> moved = new HashSet<>();
                if (known) {
                    for (List<String> section : w.getBlockPath()) {
                        if (section.size() != old.size()) {
                            continue; // not made with these dimensions in front: matched nothing before either
                        }
                        List<String> projected = new ArrayList<>(at.length);
                        for (int k : at) {
                            projected.add(section.get(k));
                        }
                        moved.add(projected);
                    }
                }
                w.getBlockPath().clear();
                w.getBlockPath().addAll(moved); // empty: everywhere
            }
        }
    }
}
