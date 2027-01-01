package com.proclos.colibriweb.rest.etl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReadOnlySqlTest {

    private static void reads(String sql) {
        assertDoesNotThrow(() -> ReadOnlySql.check(sql), sql);
    }

    private static String refused(String sql) {
        EtlApiException e = assertThrows(EtlApiException.class, () -> ReadOnlySql.check(sql), sql);
        assertEquals(400, e.getStatus().getStatusCode());
        return e.getMessage();
    }

    @Test
    void readsPass() {
        reads("select 1");
        reads("SELECT a, b FROM t WHERE c = 'x';");
        reads("  -- the rows\n  with x as (select 1 as a) select * from x");
        reads("(select 1) union (select 2)");
        reads("select \"update\", `delete` from t"); // quoted names
        reads("select 'insert into t values (1); delete from t' as text"); // in a string
        reads("select a /* delete from t; */ from t");
        reads("show tables");
        reads("describe orders");
        reads("values (1), (2)");
        reads("select * from t where d > '${start}'"); // a variable left in counts as a value
        reads("select replace(name, 'a', 'b') from t"); // the function replace
    }

    /** CodeQL java/polynomial-redos: the pattern for variables took quadratic time on many "${" without "}". */
    @Test
    void manyOpenVariablesStayFast() {
        String sql = "select 1 where a = '" + "${{".repeat(100_000) + "'";
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> reads(sql));
    }

    @Test
    void aJsonEventQueryPasses() {
        reads("select case when cast(v2.orderdata->>'$.event' as CHAR) > '' then cast(v2.orderdata->>'$.event' as CHAR) else 'OTHER' end as event,\n"
                + "DATE_FORMAT(STR_TO_DATE(cast(v2.orderdata->>'$.dateTo' as CHAR),'%Y%m%d'),'%Y-%m-%d') as dateTo, ${year} as year from\n"
                + "(select orderdata_id, max(pid) as pid from orders group by orderdata_id) as v\n"
                + "inner join orders v2 on v2.pid = v.pid\n"
                + "left outer join (select bz.performance, bz.supplier as company from bookings bz where bz.supplier is not null group by bz.performance, bz.supplier) perf on perf.performance = v2.orderdata_id\n"
                + "where perf.performance is not null or STR_TO_DATE(cast(v2.orderdata->>'$.dateTo' as CHAR),'%Y%m%d') >= CURDATE()\n"
                + "order by 1");
    }

    @Test
    void writesAreRefused() {
        assertTrue(refused("delete from t").contains("starts with delete"));
        refused("update t set a = 1");
        refused("insert into t values (1)");
        refused("drop table t");
        refused("truncate t");
        refused("call do_something()");
        refused("set session transaction read write");
        assertTrue(refused("with d as (delete from t returning *) select * from d").contains("'delete'"));
        refused("select * into newtable from t");
        refused("select * from t into outfile '/tmp/x'");
        refused("select * from t for update");
        refused("select * from t lock in share mode");
        refused("");
    }

    @Test
    void secondStatementsAreRefused() {
        assertTrue(refused("select 1; delete from t").contains("one statement"));
        refused("select 1; select 2");
    }

    @Test
    void dialectTricksCannotHideCode() {
        refused("select 1 /*! ; delete from t */"); // MySQL runs /*! ... */
        refused("select E'\\'' ; delete from t; --'"); // PostgreSQL E-string: the backslash escapes
        refused("select 1 # ; delete from t"); // '#' is no comment here: refused, not passed
        refused("select 1 --1; delete from t"); // '--' without a blank is no comment
        refused("select $$x$$; delete from t");
    }
}
