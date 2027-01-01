package com.proclos.colibriweb.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.hibernate.SessionFactory;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;

/**
 * Builds Hibernate's mapping model of all entities, without a database: the step where a mapping Hibernate refuses
 * fails at application start (Hibernate 7.4 and {@code targetEntity = Component.class} on a {@code List<Connection>},
 * 2026-11-06), which no other test reaches. Catches such errors at the next Quarkus/Hibernate update.
 */
class EntityMappingTest {

    private static List<Class<?>> mappedClasses() throws IOException, URISyntaxException, ClassNotFoundException {
        // the main classes' directory (target/classes), not test-classes, which has the same packages
        Path base = Path.of(com.proclos.colibriweb.entity.etl.Project.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> files = Files.walk(base.resolve("com/proclos/colibriweb"))) {
            for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".class"))::iterator) {
                String name = base.relativize(file).toString().replace('/', '.').replaceAll("\\.class$", "");
                if (name.contains("$")) {
                    continue;
                }
                Class<?> type = Class.forName(name, false, EntityMappingTest.class.getClassLoader());
                if (type.isAnnotationPresent(Entity.class) || type.isAnnotationPresent(MappedSuperclass.class)
                        || type.isAnnotationPresent(Embeddable.class)) {
                    classes.add(type);
                }
            }
        }
        return classes;
    }

    @Test
    void hibernateAcceptsAllMappings() throws Exception {
        List<Class<?>> classes = mappedClasses();
        assertFalse(classes.isEmpty(), "no entity classes found");
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                .applySetting("hibernate.temp.use_jdbc_metadata_defaults", "false")
                .build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            classes.forEach(sources::addAnnotatedClass);
            Metadata metadata = sources.buildMetadata();
            assertTrue(metadata.getEntityBindings().size() >= 40, "entities mapped: " + metadata.getEntityBindings().size());
            // the JPA metamodel, where the targetEntity check sits, is built with the session factory
            try (SessionFactory factory = metadata.buildSessionFactory()) {
                assertTrue(factory.getMetamodel().getEntities().size() >= 40);
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
