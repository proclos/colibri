package com.proclos.etl.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URL;
import java.util.concurrent.atomic.AtomicInteger;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;

import org.codehaus.groovy.control.CompilerConfiguration;
import org.junit.jupiter.api.Test;

import groovy.lang.GroovyShell;
import groovy.lang.Script;

class LookupCachingClassLoaderTest {

    /** Delegates to the test's loader and counts what reaches it. */
    static final class CountingParent extends ClassLoader {
        final AtomicInteger classLookups = new AtomicInteger();
        final AtomicInteger resourceLookups = new AtomicInteger();

        CountingParent() {
            super(LookupCachingClassLoaderTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            classLookups.incrementAndGet();
            return super.loadClass(name, resolve);
        }

        @Override
        public URL getResource(String name) {
            resourceLookups.incrementAndGet();
            return super.getResource(name);
        }
    }

    @Test
    void aMissingClassIsAskedForOnce() {
        CountingParent parent = new CountingParent();
        LookupCachingClassLoader loader = LookupCachingClassLoader.forParent(parent);
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("groovy.lang.NoSuchThing"));
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("groovy.lang.NoSuchThing"));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("groovy.lang.NoSuchThing", false, loader));
        assertEquals(1, parent.classLookups.get());
    }

    @Test
    void foundClassesAreTheParentsOwn() throws Exception {
        CountingParent parent = new CountingParent();
        LookupCachingClassLoader loader = LookupCachingClassLoader.forParent(parent);
        assertSame(Script.class, loader.loadClass(Script.class.getName()));
        assertSame(LookupCachingClassLoaderTest.class, loader.loadClass(LookupCachingClassLoaderTest.class.getName()));
    }

    @Test
    void aMissingResourceIsAskedForOnceAndFoundOnesPassThrough() {
        CountingParent parent = new CountingParent();
        LookupCachingClassLoader loader = LookupCachingClassLoader.forParent(parent);
        assertNull(loader.getResource("groovy/lang/NoSuchThing.groovy"));
        assertNull(loader.getResource("groovy/lang/NoSuchThing.groovy"));
        assertNull(loader.getResourceAsStream("groovy/lang/NoSuchThing.groovy"));
        assertEquals(1, parent.resourceLookups.get());
        assertNotNull(loader.getResource("groovy/lang/Script.class"));
        assertNotNull(loader.getResource("groovy/lang/Script.class"));
        assertEquals(3, parent.resourceLookups.get());
    }

    @Test
    void oneInstancePerParent() {
        CountingParent parent = new CountingParent();
        LookupCachingClassLoader loader = LookupCachingClassLoader.forParent(parent);
        assertSame(loader, LookupCachingClassLoader.forParent(parent));
        assertSame(loader, LookupCachingClassLoader.forParent(loader));
    }

    @Test
    void groovyCompilesAndRunsThroughIt() {
        CountingParent parent = new CountingParent();
        LookupCachingClassLoader loader = LookupCachingClassLoader.forParent(parent);
        // capitalized variables, as in the ETL functions: Groovy tries them as classes first
        String text = "import java.math.*\nreturn new BigDecimal(Preis).add(BigDecimal.ONE).toString() + Name";
        Script first = new GroovyShell(loader, new CompilerConfiguration()).parse(text);
        first.setProperty("Preis", "41");
        first.setProperty("Name", "x");
        assertEquals("42x", first.run());
        int afterFirst = parent.classLookups.get();
        new GroovyShell(loader, new CompilerConfiguration()).parse(text);
        int second = parent.classLookups.get() - afterFirst;
        // the second compile asks the parent only for what it found the first time
        assertEquals(true, second < afterFirst / 2, "parent lookups: first " + afterFirst + ", second " + second);
    }

    @Test
    void theScriptEngineTakesItFromTheContext() throws Exception {
        ScriptEngine engine = LookupCachingClassLoader.callWithContext(() -> new ScriptEngineManager().getEngineByName("groovy"));
        assertEquals(3, ((Number) engine.eval("1 + 2")).intValue());
        ClassLoader groovyLoader = ((org.codehaus.groovy.jsr223.GroovyScriptEngineImpl) engine).getClassLoader();
        assertSame(LookupCachingClassLoader.forContext(), groovyLoader.getParent());
    }
}
