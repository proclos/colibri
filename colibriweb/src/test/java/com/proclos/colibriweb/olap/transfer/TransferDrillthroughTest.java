package com.proclos.colibriweb.olap.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

/** The rows of a relayed drill-through come back as a processor with the source's column types (OLAP transfer). */
class TransferDrillthroughTest {

    @Test
    void theResultIsReadAsTypedRows() throws Exception {
        TransferDrillthrough.Result result = new TransferDrillthrough.Result("OK", null, null,
                List.of(new TransferDrillthrough.Column("Geldhalter", "java.lang.String"), new TransferDrillthrough.Column("Value", "java.lang.Double"),
                        new TransferDrillthrough.Column("ticket", "java.lang.Integer")),
                List.of(List.of("TWMW", "73.0", "12"), Arrays.asList("PCHW", null, "not a number")));
        IProcessor p = TransferDrillthrough.processor(result);
        Row header = p.current();
        assertEquals(3, header.size());
        assertEquals(Double.class, header.getColumn(1).getValueType());
        assertEquals("TWMW", p.next().getColumn(0).getValue());
        assertEquals(73.0, p.current().getColumn(1).getValue());
        assertEquals(12, p.current().getColumn(2).getValue());
        p.next();
        assertNull(p.current().getColumn(1).getValue());
        assertEquals("not a number", p.current().getColumn(2).getValue(), "a value that isn't a number stays text");
        assertNull(p.next());
    }

    @Test
    void anUnknownTypeIsText() throws Exception {
        TransferDrillthrough.Result result = new TransferDrillthrough.Result("OK", null, null, List.of(new TransferDrillthrough.Column("x", "no.such.Type")),
                List.of(List.of("a")));
        IProcessor p = TransferDrillthrough.processor(result);
        assertEquals(String.class, p.current().getColumn(0).getValueType());
        assertEquals("a", p.next().getColumn(0).getValue());
    }
}
