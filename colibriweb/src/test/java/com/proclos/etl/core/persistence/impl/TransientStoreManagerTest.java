package com.proclos.etl.core.persistence.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.persistence.PersistorDefinition;

/**
 * A store written again under names that differ only in case keeps its schema and table: the names are quoted, so
 * the new case would write a second table beside the old one (older drill-through stores have upper case names).
 */
class TransientStoreManagerTest {

    private static Locator locator(String schema, String table) throws Exception {
        Locator loc = Locator.parse("Orders2022.Orders");
        loc.setUseContextAsDefaultSchema(false);
        loc.setPersistentSchema(schema);
        loc.setPersistentTable(table);
        return loc;
    }

    /** A store as the colibri store manager loads it from its entry: names, no definition. */
    private static TransientStore persisted(String schema, String table) {
        return new TransientStore(null) {
            @Override
            public String getSchemaName() {
                return schema;
            }

            @Override
            public String getTableName() {
                return table;
            }
        };
    }

    @Test
    void keepsNamesThatDifferOnlyInCase() throws Exception {
        Locator newDef = locator("biker", "Orders");
        new TransientStoreManager().keepPersistentNames(persisted("BIKER", "ORDERS"), newDef);
        assertEquals("BIKER", newDef.getPersistentSchema());
        assertEquals("ORDERS", newDef.getPersistentTable());
    }

    @Test
    void takesNamesThatReallyChange() throws Exception {
        Locator newDef = locator("2023", "Orders");
        new TransientStoreManager().keepPersistentNames(persisted("2022", "Abrechnungen"), newDef);
        assertEquals("2023", newDef.getPersistentSchema());
        assertEquals("Orders", newDef.getPersistentTable());
    }

    @Test
    void comparesWithTheDefinitionOfAStoreInUse() throws Exception {
        PersistorDefinition definition = new PersistorDefinition();
        definition.setLocator(locator("2022", "ORDERS"));
        Locator newDef = locator("2022", "Orders");
        new TransientStoreManager().keepPersistentNames(new TransientStore(definition), newDef);
        assertEquals("ORDERS", newDef.getPersistentTable());
    }
}
