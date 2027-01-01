package com.proclos.colibriweb.entity.olap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * The changes an import makes to who may see what ({@link IGroupAccessible#fromAccessXML}: viewer groups of the project,
 * its dashboards and views follow the file), collected per thread while {@link #collect} runs, so that a restore can
 * report them (production-readiness B5; before 2026-10-23 they happened silently).
 */
public final class AccessChanges {

    private static final ThreadLocal<List<String>> CURRENT = new ThreadLocal<>();

    private AccessChanges() {
    }

    /** Runs the import, returning its result; the changes it made are added to changes. */
    public static <T> T collect(List<String> changes, Callable<T> importer) throws Exception {
        List<String> previous = CURRENT.get();
        CURRENT.set(changes);
        try {
            return importer.call();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /** Records one object's change, when something changed or the file named groups that don't exist here. */
    static void record(String object, Collection<String> before, Collection<String> after, Collection<String> missing) {
        List<String> changes = CURRENT.get();
        if (changes == null) {
            return;
        }
        List<String> added = new ArrayList<>(after);
        added.removeAll(before);
        List<String> removed = new ArrayList<>(before);
        removed.removeAll(after);
        if (added.isEmpty() && removed.isEmpty() && missing.isEmpty()) {
            return;
        }
        List<String> parts = new ArrayList<>();
        if (!added.isEmpty()) {
            parts.add("groups added: " + String.join(", ", added));
        }
        if (!removed.isEmpty()) {
            parts.add("groups removed: " + String.join(", ", removed));
        }
        if (!missing.isEmpty()) {
            parts.add("groups of the file that don't exist here (left out): " + String.join(", ", missing));
        }
        changes.add(object + ": " + String.join("; ", parts));
    }
}
