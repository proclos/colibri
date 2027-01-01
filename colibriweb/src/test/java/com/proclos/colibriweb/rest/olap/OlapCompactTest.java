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
package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.JocCapability;

/** The OLAP API's compact: fluxolap only (embedded or a server), an unknown database or cube is a 404. */
class OlapCompactTest {

    private final List<String> calls = new ArrayList<>();

    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, a) -> answer.apply(m.getName(), a)));
    }

    private IConnection connection(boolean fluxolap) {
        ICube cube = proxy(ICube.class, (m, a) -> {
            calls.add(m);
            return null;
        });
        IDatabase db = proxy(IDatabase.class, (m, a) -> m.equals("getCubeByName") && a[0].equals("Sales") ? cube : null);
        return proxy(IConnection.class, (m, a) -> switch (m) {
            case "supports" -> fluxolap && a[0] == JocCapability.ENGINE_STATISTICS;
            case "getDatabaseByName" -> a[0].equals("Biker") ? db : null;
            default -> null;
        });
    }

    @Test
    void compactsTheCube() {
        OlapDatabases.compact(connection(true), "Biker", "Sales");
        assertEquals(List.of("compact"), calls);
    }

    @Test
    void refusesWhatIsUnknownAndOtherEngines() {
        assertEquals(404, status(() -> OlapDatabases.compact(connection(true), "Biker", "Nope")));
        assertEquals(404, status(() -> OlapDatabases.compact(connection(true), "Nope", "Sales")));
        assertEquals(501, status(() -> OlapDatabases.compact(connection(false), "Biker", "Sales")));
        assertEquals(List.of(), calls);
    }

    private static int status(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(OlapApiException.class, call).getStatus().getStatusCode();
    }
}
