package com.proclos.etl.components.connection.adaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;


/** H2's linked tables: values with quotes stay one literal (CodeQL java/concatenated-sql-query). */
class H2LiteralTest {

    @Test
    void aQuoteDoesNotEndTheLiteral() {
        assertEquals("'it''s'", H2.literal("it's"));
        assertEquals("''", H2.literal(null));
        assertEquals("'select * from t where a = ''x'''", H2.literal("select * from t where a = 'x'"));
    }
}
