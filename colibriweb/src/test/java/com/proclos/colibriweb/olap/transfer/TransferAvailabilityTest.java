package com.proclos.colibriweb.olap.transfer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IConnection;
import com.proclos.joc.JocCapability;

/** Copies of OLAP databases are part of the subscription: only an engine that keeps databases read-only takes part. */
class TransferAvailabilityTest {

    private static IConnection connection(Set<JocCapability> capabilities) {
        return (IConnection) Proxy.newProxyInstance(IConnection.class.getClassLoader(), new Class<?>[] { IConnection.class }, (proxy, method, args) -> {
            if (method.getName().equals("supports")) {
                return capabilities.contains(args[0]);
            }
            throw new UnsupportedOperationException(method.getName());
        });
    }

    @Test
    void the_embedded_engine_takes_part() {
        assertTrue(OlapTransferService.available(connection(Set.of(JocCapability.WRITE, JocCapability.READ_ONLY_DATABASES, JocCapability.EMBEDDED))));
    }

    @Test
    void a_fluxolap_server_or_palo_does_not() {
        assertFalse(OlapTransferService.available(connection(Set.of(JocCapability.WRITE, JocCapability.BACKUP_RESTORE, JocCapability.ENGINE_STATISTICS))));
        assertFalse(OlapTransferService.available(connection(Set.of(JocCapability.WRITE, JocCapability.RULES))));
    }

    @Test
    void no_engine_does_not() {
        assertFalse(OlapTransferService.available((IConnection) null));
    }
}
