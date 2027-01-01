package com.proclos.etl.core.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drivers an administrator places in the drivers directory (2026-12-17: colibri ships no driver whose licence forbids it).
 * The test driver is compiled into a jar of a temporary directory, so the application's class loader can't see it, as
 * with a vendor's driver.
 */
class ExternalJdbcDriversTest {

    @TempDir
    Path dir;

    @AfterEach
    void unset() {
        System.clearProperty(ExternalJdbcDrivers.PROPERTY);
        ExternalJdbcDrivers.registeredDrivers(); // reads the (now unset) directory again: the test drivers go
    }

    /** A driver that accepts jdbc:<prefix>: and answers every connect with an SQLException naming itself. */
    private Path driverJar(String className, String prefix, boolean declared) throws IOException {
        Path src = Files.createTempDirectory(dir, "src");
        String simple = className.substring(className.lastIndexOf('.') + 1);
        String pkg = className.substring(0, className.lastIndexOf('.'));
        Path java = src.resolve(simple + ".java");
        Files.writeString(java, "package " + pkg + ";\n"
                + "public class " + simple + " implements java.sql.Driver {\n"
                + "  public java.sql.Connection connect(String url, java.util.Properties p) throws java.sql.SQLException {\n"
                + "    if (!acceptsURL(url)) return null; throw new java.sql.SQLException(\"" + simple + " reached\"); }\n"
                + "  public boolean acceptsURL(String url) { return url.startsWith(\"jdbc:" + prefix + ":\"); }\n"
                + "  public java.sql.DriverPropertyInfo[] getPropertyInfo(String u, java.util.Properties p) { return new java.sql.DriverPropertyInfo[0]; }\n"
                + "  public int getMajorVersion() { return 7; }\n"
                + "  public int getMinorVersion() { return 1; }\n"
                + "  public boolean jdbcCompliant() { return false; }\n"
                + "  public java.util.logging.Logger getParentLogger() { return null; }\n"
                + "}\n");
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, "-d", src.toString(), java.toString()));
        Path jar = dir.resolve(simple.toLowerCase() + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            String entry = className.replace('.', '/') + ".class";
            out.putNextEntry(new JarEntry(entry));
            out.write(Files.readAllBytes(src.resolve(pkg.replace('.', '/')).resolve(simple + ".class")));
            if (declared) {
                out.putNextEntry(new JarEntry("META-INF/services/java.sql.Driver"));
                out.write((className + "\n").getBytes());
            }
        }
        return jar;
    }

    @Test
    void aDeclaredDriverIsFoundByItsUrl() throws Exception {
        driverJar("vendor.one.OneDriver", "one", true);
        System.setProperty(ExternalJdbcDrivers.PROPERTY, dir.toString());
        ExternalJdbcDrivers.load(null);
        assertEquals(List.of("vendor.one.OneDriver 7.1"), ExternalJdbcDrivers.registeredDrivers());
        SQLException e = assertThrows(SQLException.class, () -> DriverManager.getConnection("jdbc:one://host/db", "u", "p"));
        assertEquals("OneDriver reached", e.getMessage());
    }

    @Test
    void aDriverNamedByTheConnectionIsLoadedWithoutADeclaration() throws Exception {
        driverJar("vendor.two.TwoDriver", "two", false);
        System.setProperty(ExternalJdbcDrivers.PROPERTY, dir.toString());
        ExternalJdbcDrivers.load("vendor.two.TwoDriver");
        SQLException e = assertThrows(SQLException.class, () -> DriverManager.getConnection("jdbc:two://host/db", "u", "p"));
        assertEquals("TwoDriver reached", e.getMessage());
    }

    @Test
    void aJarAddedLaterIsReadWithoutARestart() throws Exception {
        System.setProperty(ExternalJdbcDrivers.PROPERTY, dir.toString());
        ClassNotFoundException missing = assertThrows(ClassNotFoundException.class, () -> ExternalJdbcDrivers.load("vendor.three.ThreeDriver"));
        assertTrue(missing.getMessage().contains("Place the driver's jar in " + dir), missing.getMessage());
        driverJar("vendor.three.ThreeDriver", "three", true);
        ExternalJdbcDrivers.load("vendor.three.ThreeDriver");
        assertEquals(List.of("vendor.three.ThreeDriver 7.1"), ExternalJdbcDrivers.registeredDrivers());
    }

    @Test
    void withoutADirectoryTheMessageSaysHowToSetIt() {
        ClassNotFoundException missing = assertThrows(ClassNotFoundException.class, () -> ExternalJdbcDrivers.load("vendor.none.NoDriver"));
        assertTrue(missing.getMessage().contains(ExternalJdbcDrivers.ENVIRONMENT), missing.getMessage());
    }

    @Test
    void bundledDriversNeedNoDirectory() throws Exception {
        ExternalJdbcDrivers.load("org.postgresql.Driver");
    }
}
