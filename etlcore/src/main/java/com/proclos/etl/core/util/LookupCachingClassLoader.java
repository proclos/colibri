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

package com.proclos.etl.core.util;

import java.net.URL;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;

/**
 * The parent class loader for script compilers (Groovy): delegates everything to its parent and remembers the names
 * the parent did not find, classes and resources.
 * <p>
 * Groovy's compiler tries every unknown name of a script as a class, in each default import package, each star import
 * and as a {@code .groovy} source: hundreds of failed lookups for a small script. In the packaged application the
 * parent is Quarkus's {@code RunnerClassLoader}, which keeps only four jars open after startup and reopens a jar for
 * nearly each of those misses (about 1 ms each); see {@code resource/doc-internal/fixes/groovy-compile-runner-classloader.md}.
 * <p>
 * Safe because the parent's classes and resources do not change while it lives (a dev mode restart brings a new parent,
 * so a new instance); classes compiled from scripts are defined by the Groovy class loader below this one, never here.
 * This loader defines no classes, so every class it returns is the parent's.
 */
public final class LookupCachingClassLoader extends ClassLoader {

	static {
		registerAsParallelCapable();
	}

	/** Upper bound per set; a script text generated per row could otherwise grow it without end. */
	private static final int MAX_REMEMBERED = 100_000;

	private static final Map<ClassLoader, LookupCachingClassLoader> byParent = new WeakHashMap<>();

	private final Set<String> missingClasses = ConcurrentHashMap.newKeySet();
	private final Set<String> missingResources = ConcurrentHashMap.newKeySet();

	private LookupCachingClassLoader(ClassLoader parent) {
		super(parent);
	}

	/** The shared instance for the given parent. */
	public static LookupCachingClassLoader forParent(ClassLoader parent) {
		if (parent instanceof LookupCachingClassLoader own) {
			return own;
		}
		synchronized (byParent) {
			return byParent.computeIfAbsent(parent, LookupCachingClassLoader::new);
		}
	}

	/**
	 * The shared instance for the current thread's context class loader, the parent script compilers use by default
	 * (falls back to this class's loader when the thread has none).
	 */
	public static LookupCachingClassLoader forContext() {
		ClassLoader context = Thread.currentThread().getContextClassLoader();
		return forParent(context != null ? context : LookupCachingClassLoader.class.getClassLoader());
	}

	/**
	 * Runs {@code action} with {@link #forContext()} as the thread's context class loader, for libraries that take their
	 * parent loader from there (the JSR-223 Groovy engine at creation).
	 */
	public static <T> T callWithContext(Callable<T> action) throws Exception {
		Thread thread = Thread.currentThread();
		ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(forContext());
		try {
			return action.call();
		} finally {
			thread.setContextClassLoader(previous);
		}
	}

	@Override
	protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
		if (missingClasses.contains(name)) {
			throw new RememberedMiss(name);
		}
		try {
			return getParent().loadClass(name);
		} catch (ClassNotFoundException e) {
			remember(missingClasses, name);
			throw e;
		}
	}

	@Override
	public URL getResource(String name) {
		if (missingResources.contains(name)) {
			return null;
		}
		URL url = getParent().getResource(name);
		if (url == null) {
			remember(missingResources, name);
		}
		return url;
	}

	private static void remember(Set<String> set, String name) {
		if (set.size() >= MAX_REMEMBERED) {
			set.clear();
		}
		set.add(name);
	}

	/** Number of remembered misses, classes and resources (for tests and diagnostics). */
	public int rememberedMisses() {
		return missingClasses.size() + missingResources.size();
	}

	/** A miss answered from memory: no stack trace, which would cost more than the lookup it saves. */
	private static final class RememberedMiss extends ClassNotFoundException {
		private static final long serialVersionUID = 1L;

		RememberedMiss(String name) {
			super(name);
		}

		@Override
		public synchronized Throwable fillInStackTrace() {
			return this;
		}
	}
}
