package com.proclos.etl.core.source.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;

class DataFilterTest {

    private static DataFilter filter(String type, String... inputs) throws ConfigurationException {
        return new DataFilter("<filter type=\"" + type + "\">" + String.join("", inputs) + "</filter>");
    }

    /** conditions as "type operator value", value "-" for none */
    private static String input(String column, String... conditions) {
        StringBuilder xml = new StringBuilder("<input nameref=\"" + column + "\">");
        for (String condition : conditions) {
            String[] c = condition.split(" ", 3);
            xml.append("<condition type=\"" + c[0] + "\" operator=\"" + c[1] + "\"" + ("-".equals(c[2]) ? "" : " value=\"" + c[2] + "\"") + "/>");
        }
        return xml.append("</input>").toString();
    }

    /** whether the filter accepts a row of the columns "id", "type" and "text" */
    private static boolean accepts(DataFilter filter, Object id, String type, String text) throws ConfigurationException, com.proclos.etl.core.component.ComponentRuntimeException {
        Row row = new Row();
        for (Object[] c : new Object[][] { { "id", id }, { "type", type }, { "text", text } }) {
            Column column = new Column((String) c[0]);
            column.setValue(c[1]);
            row.addColumn(column);
        }
        RowFilter rowFilter = filter.toRowFilter();
        rowFilter.init(row);
        return rowFilter.evaluate(row);
    }

    @Test
    void conditionsOfDifferentColumnsCombineWithAnd() throws Exception {
        DataFilter filter = filter("and", input("id", "accept inRange [10,20]"), input("type", "accept equal RETURN"));
        assertTrue(accepts(filter, 10, "RETURN", "x"));
        assertTrue(accepts(filter, 20, "return", "x")); // equal ignores case
        assertFalse(accepts(filter, 21, "RETURN", "x"));
        assertFalse(accepts(filter, 15, "INVOICE", "x"));
    }

    @Test
    void conditionsOfDifferentColumnsCombineWithOr() throws Exception {
        DataFilter filter = filter("or", input("id", "accept equal 5"), input("type", "accept equal RETURN"));
        assertTrue(accepts(filter, 5, "INVOICE", "x"));
        assertTrue(accepts(filter, 6, "RETURN", "x"));
        assertFalse(accepts(filter, 6, "INVOICE", "x"));
    }

    @Test
    void conditionsOfOneColumnAreAlternativesAndDenyDrops() throws Exception {
        DataFilter either = filter("and", input("type", "accept equal RETURN", "accept equal FAIL"));
        assertTrue(accepts(either, 1, "RETURN", "x"));
        assertTrue(accepts(either, 1, "FAIL", "x"));
        assertFalse(accepts(either, 1, "INVOICE", "x"));
        DataFilter not = filter("and", input("type", "deny equal INVOICE"));
        assertTrue(accepts(not, 1, "RETURN", "x"));
        assertFalse(accepts(not, 1, "INVOICE", "x"));
    }

    @Test
    void otherOperators() throws Exception {
        assertTrue(accepts(filter("and", input("text", "accept contains split")), 1, "x", "the Split failed"));
        assertFalse(accepts(filter("and", input("text", "accept contains split")), 1, "x", "fine"));
        assertTrue(accepts(filter("and", input("text", "accept like ^\\d+-101$")), 1, "x", "1097-101"));
        assertFalse(accepts(filter("and", input("text", "accept like ^\\d+-101$")), 1, "x", "1097-102"));
        assertTrue(accepts(filter("and", input("text", "accept isEmpty -")), 1, "x", null));
        assertFalse(accepts(filter("and", input("text", "accept isEmpty -")), 1, "x", "a"));
        assertTrue(accepts(filter("and", input("id", "accept inRange [,5]")), -3, "x", "a"));
        assertTrue(accepts(filter("and", input("id", "accept inRange (10,]")), 11, "x", "a"));
        assertFalse(accepts(filter("and", input("id", "accept inRange (10,]")), 10, "x", "a"));
    }

    @Test
    void numericConditionsArePassedOnToTheDatabase() throws Exception {
        assertEquals("(id >= 10 and id <= 20)", filter("and", input("id", "accept inRange [10,20]")).toSqlCondition());
        assertEquals("(id > 10 and id < 20.5)", filter("and", input("id", "accept inRange (10,20.5)")).toSqlCondition());
        assertEquals("id >= 100", filter("and", input("id", "accept inRange [100,]")).toSqlCondition());
        assertEquals("id <= 5", filter("and", input("id", "accept inRange [,5]")).toSqlCondition());
        assertEquals("id < -5", filter("and", input("id", "accept inRange [,-5)")).toSqlCondition());
        assertEquals("order_id = '7221225486849'", filter("and", input("order_id", "accept equal 7221225486849")).toSqlCondition());
        assertEquals("(id = '1' or id >= 10)", filter("and", input("id", "accept equal 1", "accept inRange [10,]")).toSqlCondition());
        assertEquals("select * from (select * from persist) data_filter_ where id = '1'",
                filter("and", input("id", "accept equal 1")).restrictQuery(" select * from persist; "));
    }

    @Test
    void onlyThePartTheDatabaseEvaluatesLikeTheEngineIsPassedOn() throws Exception {
        // of an "and" the conditions that can be passed on restrict, the others are left to the engine
        assertEquals("id >= 10", filter("and", input("id", "accept inRange [10,]"), input("type", "accept equal RETURN"), input("text", "accept like x")).toSqlCondition());
        // a denying condition is left to the engine, the accepting ones of the column still restrict
        assertEquals("id >= 10", filter("and", input("id", "accept inRange [10,]", "deny equal 15")).toSqlCondition());
        // not: text, alternatives of which one cannot be passed on, only denying, "or", other names than plain ones
        assertNull(filter("and", input("type", "accept equal RETURN")).toSqlCondition());
        assertNull(filter("and", input("id", "accept equal 1", "accept like ^2")).toSqlCondition());
        assertNull(filter("and", input("id", "deny equal 1")).toSqlCondition());
        assertNull(filter("or", input("id", "accept equal 1"), input("type", "accept equal RETURN")).toSqlCondition());
        assertNull(filter("and", input("id; drop table x", "accept equal 1")).toSqlCondition());
        assertNull(filter("and", input("invoice id", "accept equal 1")).toSqlCondition());
        assertNull(filter("and", input("type", "accept equal RETURN")).restrictQuery("select 1"));
    }

    @Test
    void invalidFiltersAreRejected() {
        assertEquals("The filter has no condition.", assertThrows(ConfigurationException.class, () -> new DataFilter("<filter/>")).getMessage());
        assertEquals("Filter type xor is not defined. Use and, or.", assertThrows(ConfigurationException.class, () -> filter("xor", input("id", "accept equal 1"))).getMessage());
        assertEquals("Filter operator matches is not defined. Use equal, contains, like, inRange, inAlphaRange, isEmpty.",
                assertThrows(ConfigurationException.class, () -> filter("and", input("id", "accept matches 1"))).getMessage());
        assertEquals("Filter operator script is not defined. Use equal, contains, like, inRange, inAlphaRange, isEmpty.",
                assertThrows(ConfigurationException.class, () -> filter("and", input("id", "accept script 1"))).getMessage());
        assertEquals("Condition type maybe is not defined. Use accept, deny.",
                assertThrows(ConfigurationException.class, () -> filter("and", input("id", "maybe equal 1"))).getMessage());
        assertEquals("A script is not possible in the filter of a data request.",
                assertThrows(ConfigurationException.class, () -> new DataFilter("<filter><script>return true</script></filter>")).getMessage());
        assertThrows(ConfigurationException.class, () -> filter("and", input("id", "accept inRange 10..20")));
        assertThrows(ConfigurationException.class, () -> new DataFilter("not xml"));
        assertThrows(ConfigurationException.class, () -> new DataFilter("<filter><input nameref=\"id\"/></filter>"));
    }
}
