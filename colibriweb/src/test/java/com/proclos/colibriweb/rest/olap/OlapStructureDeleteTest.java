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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;

/**
 * The OLAP API's delete of one cube or dimension: a cube shown by Views only with force, a dimension only once no cube uses it,
 * system objects never; what is deleted is saved.
 */
class OlapStructureDeleteTest {

    private final List<String> calls = new ArrayList<>();

    private static <T> T proxy(Class<T> type, java.util.function.Function<String, Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, a) -> answer.apply(m.getName())));
    }

    private ICube cube(String name, CubeType type) {
        return proxy(ICube.class, m -> switch (m) {
            case "getName" -> name;
            case "getType" -> type;
            default -> null;
        });
    }

    private IDimension dimension(String name, DimensionType type) {
        return proxy(IDimension.class, m -> switch (m) {
            case "getName" -> name;
            case "getType" -> type;
            default -> null;
        });
    }

    private IDatabase database(ICube cube, IDimension dimension, ICube... usingDimension) {
        return (IDatabase) Proxy.newProxyInstance(IDatabase.class.getClassLoader(), new Class<?>[] { IDatabase.class }, (p, m, a) -> {
            switch (m.getName()) {
                case "getCubeByName":
                    return cube != null && cube.getName().equals(a[0]) ? cube : null;
                case "getDimensionByName":
                    return dimension != null && dimension.getName().equals(a[0]) ? dimension : null;
                case "getCubes":
                    return usingDimension;
                case "removeCube":
                    calls.add("removeCube " + ((ICube) a[0]).getName());
                    return null;
                case "removeDimension":
                    calls.add("removeDimension " + ((IDimension) a[0]).getName());
                    return null;
                case "save":
                    calls.add("save");
                    return null;
                default:
                    return null;
            }
        });
    }

    private static final List<OlapDatabases.ViewUse> ONE_VIEW = List.of(new OlapDatabases.ViewUse(7, "Sales by region", "Biker", false));

    @Test
    void aCubeWithoutViewsIsDeletedAndSaved() {
        OlapDatabases.deleteCube(database(cube("Turnover", CubeType.CUBE_NORMAL), null), "Turnover", List::of, false);
        assertEquals(List.of("removeCube Turnover", "save"), calls);
    }

    @Test
    void aCubeShownByViewsNeedsForce() {
        IDatabase db = database(cube("Sales", CubeType.CUBE_NORMAL), null);
        OlapApiException e = assertThrows(OlapApiException.class, () -> OlapDatabases.deleteCube(db, "Sales", () -> ONE_VIEW, false));
        assertTrue(e.getMessage().contains("Biker: Sales by region (7)") && e.getMessage().contains("force=true"), e.getMessage());
        assertTrue(calls.isEmpty());
        OlapDatabases.deleteCube(db, "Sales", () -> ONE_VIEW, true);
        assertEquals(List.of("removeCube Sales", "save"), calls);
    }

    @Test
    void unknownAndSystemCubesAreRefused() {
        assertThrows(OlapApiException.class, () -> OlapDatabases.deleteCube(database(null, null), "Nope", List::of, true));
        OlapApiException e = assertThrows(OlapApiException.class,
                () -> OlapDatabases.deleteCube(database(cube("#_Rights", CubeType.CUBE_SYSTEM), null), "#_Rights", List::of, true));
        assertTrue(e.getMessage().contains("system cube"), e.getMessage());
        assertTrue(calls.isEmpty());
    }

    @Test
    void aDimensionIsDeletedOnlyWhenNoCubeUsesIt() {
        IDimension d = dimension("Department", DimensionType.DIMENSION_NORMAL);
        OlapApiException e = assertThrows(OlapApiException.class,
                () -> OlapDatabases.deleteDimension(database(null, d, cube("Turnover", CubeType.CUBE_NORMAL)), "Department"));
        assertTrue(e.getMessage().contains("Turnover") && e.getMessage().contains("delete them first"), e.getMessage());
        assertTrue(calls.isEmpty());
        // only the engine's own cubes (attribute cubes) use it: they go with it
        OlapDatabases.deleteDimension(database(null, d, cube("#_Department", CubeType.CUBE_ATTRIBUTE)), "Department");
        assertEquals(List.of("removeDimension Department", "save"), calls);
    }

    @Test
    void unknownAndSystemDimensionsAreRefused() {
        assertThrows(OlapApiException.class, () -> OlapDatabases.deleteDimension(database(null, null), "Nope"));
        assertThrows(OlapApiException.class,
                () -> OlapDatabases.deleteDimension(database(null, dimension("#_GROUP_", DimensionType.DIMENSION_SYSTEM)), "#_GROUP_"));
        assertTrue(calls.isEmpty());
    }
}
