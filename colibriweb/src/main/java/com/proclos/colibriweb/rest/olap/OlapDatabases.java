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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import com.proclos.colibriweb.olap.OlapEngineStatistics;
import com.proclos.colibriweb.olap.transfer.OlapTransferService;
import com.proclos.etl.core.config.Settings;
import com.proclos.joc.JocCapability;
import com.proclos.joc.IConnection;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CubeType;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDatabase.DatabaseType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.etl.core.olap.ConnectionManager;

import io.quarkus.arc.Arc;
import jakarta.persistence.EntityManager;
import jakarta.ws.rs.core.Response.Status;

/**
 * The databases of the shared OLAP connection for the OLAP API: the list with what is loaded (the OLAP explorer's figures), load
 * and unload one or several, and their management as in the OLAP explorer: create, delete, rename, save, read-only and sharing,
 * and the delete of one cube or dimension. The client API stays read-only; this is for the KJUB admin role. Listing loads nothing. Load and unload
 * are the embedded engine's (fluxolap); legacy Palo manages its own memory (501).
 */
final class OlapDatabases {

    /** The start of fluxolap's answer when it keeps a database loaded because it is in use ({@code DATABASE_IN_USE}). */
    static final String ENGINE_IN_USE = "database is in use";

    /** A database written to this recently, with changes not saved yet, is taken as being written (an ETL load): not unloaded. */
    static final Duration WRITING = Duration.ofSeconds(60);

    private OlapDatabases() {
    }

    /** One database: memory, cells and dimensions only when loaded; {@code lastWrite} the last write while there are unsaved changes, else null. */
    record DatabaseInfo(String name, String type, boolean loaded, Long bytes, Long cells, Integer dimensions, boolean unsavedChanges, String lastWrite,
            boolean preloaded, boolean readOnly) {
    }

    record Refused(String name, String reason) {
    }

    record UnloadResult(List<String> unloaded, List<String> kept, List<Refused> refused) {
    }

    /** A project's OLAP connection that names a database. */
    record ConnectionUse(String project, String connection, boolean projectActive) {
    }

    /** One database: the list's figures, its sharing as the OLAP explorer shows it, and the project connections that name it. */
    record DatabaseDetail(DatabaseInfo database, String sharing, List<ConnectionUse> usedBy) {
    }

    /**
     * One cube: {@code type} normal, attribute, system or user_info, its dimensions in the order of a cell's coordinates.
     * {@code uncompactedCells} were written since the last compaction (one written again counts in {@code compactedCells} too).
     * What an engine without statistics (legacy Palo) can't tell is null.
     */
    record CubeInfo(String name, String type, List<String> dimensions, Long cells, Long uncompactedCells, Long compactedCells, Long bytes, Integer locks) {
    }

    /** The cubes of a database; {@code loaded} false: it isn't in memory, its cubes show after its load. */
    record Cubes(String database, boolean loaded, List<CubeInfo> cubes) {
    }

    static IConnection connection() {
        try {
            IConnection connection = ConnectionManager.getInstance().getConnection(null);
            connection.open();
            return connection;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("The shared OLAP connection is not available: " + e.getMessage(), e);
        }
    }

    /** The databases named in the preload setting ({@code colibri.flux.preload}, else {@code colibri.olap.preload}). */
    static Set<String> preloaded() {
        String flux = Settings.getInstance().getExternalProperties().getProperty("colibri.flux.preload", "");
        String config = flux.isBlank() ? Settings.getInstance().getExternalProperties().getProperty("colibri.olap.preload", "") : flux;
        Set<String> names = new LinkedHashSet<>();
        Arrays.stream(config.split(",")).map(String::trim).filter(n -> !n.isEmpty()).forEach(names::add);
        return names;
    }

    /** The engine's figures per database name (loaded or not), empty for a connection without statistics (legacy Palo). */
    static Map<String, OlapEngineStatistics.Database> statistics(IConnection connection) {
        Map<String, OlapEngineStatistics.Database> byName = new HashMap<>();
        OlapEngineStatistics stats = OlapEngineStatistics.parse(connection.getEngineStatistics());
        if (stats != null && stats.engine() != null && stats.engine().databases() != null) {
            stats.engine().databases().forEach(d -> byName.put(d.name(), d));
        }
        return byName;
    }

    /** Whether the engine holds the database in memory now, from its statistics (fluxolap); a Palo server keeps everything loaded. */
    static boolean isLoaded(IConnection connection, String name) {
        if (!connection.supports(JocCapability.ENGINE_STATISTICS)) {
            return true;
        }
        OlapEngineStatistics.Database d = statistics(connection).get(name);
        return d != null && d.loaded();
    }

    static List<DatabaseInfo> list() {
        IConnection connection = connection();
        Map<String, OlapEngineStatistics.Database> stats = statistics(connection);
        Set<String> preloaded = preloaded();
        List<DatabaseInfo> result = new ArrayList<>();
        for (IDatabase db : connection.getDatabases()) {
            OlapEngineStatistics.Database s = stats.get(db.getName());
            boolean loaded = connection.supports(JocCapability.ENGINE_STATISTICS) ? s != null && s.loaded() : true;
            // only with unsaved changes: until its first write a database's time is when its object was made
            Instant lastWrite = connection.supports(JocCapability.ENGINE_STATISTICS) && db.isDirty() ? db.getLastModified() : null;
            result.add(new DatabaseInfo(db.getName(), db.getType() != null ? db.getType().name().replace("DATABASE_", "").toLowerCase() : null, loaded,
                    loaded && s != null ? s.bytes() : null, loaded && s != null ? s.cells() : null, loaded && s != null ? s.dimensions() : null,
                    db.isDirty(), lastWrite != null ? lastWrite.toString() : null, preloaded.contains(db.getName()), db.isReadOnly()));
        }
        return result;
    }

    static Cubes cubes(String name) {
        return cubes(connection(), name);
    }

    /** The cubes with the engine's figures; loads nothing. */
    static Cubes cubes(IConnection connection, String name) {
        IDatabase db = database(connection, name);
        if (!connection.supports(JocCapability.ENGINE_STATISTICS)) {
            return new Cubes(name, true, Arrays.stream(db.getCubes()).map(c -> new CubeInfo(c.getName(), c.getType().name().replace("CUBE_", "").toLowerCase(),
                    dimensions(c), c.getNumberOfFilledCells().longValue(), null, null, null, null)).toList());
        }
        OlapEngineStatistics.Database s = statistics(connection).get(name);
        if (s == null || !s.loaded() || s.cubes() == null) {
            return new Cubes(name, false, List.of());
        }
        return new Cubes(name, true, s.cubes().stream().map(c -> new CubeInfo(c.name(), c.cubeType(), dimensions(db.getCubeByName(c.name())), c.cells(),
                c.hotCells(), c.coldCells(), c.bytes(), c.locks())).toList());
    }

    /** Empty for a cube deleted since the statistics were taken. */
    private static List<String> dimensions(ICube cube) {
        return cube == null ? List.of() : Arrays.stream(cube.getDimensions()).map(IDimension::getName).toList();
    }

    /** A lock as {@code GET /api/olap/databases/{name}/locks} lists it ({@code PlanService.LockInfo}). */
    record LockDto(String cube, int id, boolean whole, String area, int writes, String user, String since, boolean orphaned) {
    }

    /** The locks of a database's cubes; {@code loaded} false: the database isn't in memory, its locks show after its load. */
    record Locks(String database, boolean loaded, List<LockDto> locks) {
    }

    private static com.proclos.colibriweb.olap.plan.PlanService planService() {
        return io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.plan.PlanService.class).get();
    }

    static Locks locks(String name) {
        IConnection connection = connection();
        if (!connection.supports(JocCapability.PLANNING)) {
            throw new OlapApiException(Status.NOT_IMPLEMENTED, "Locks are listed with planning only (the embedded engine)");
        }
        IDatabase db = database(connection, name);
        if (!isLoaded(connection, name)) {
            return new Locks(name, false, List.of());
        }
        List<LockDto> locks = planService().locks(db).stream()
                .map(l -> new LockDto(l.cube(), l.id(), l.whole(), l.area(), l.writes(), l.session() != null ? l.session().user() : null,
                        l.session() != null ? l.session().started().toString() : null, l.session() == null && !l.whole()))
                .toList();
        return new Locks(name, true, locks);
    }

    static Locks releaseLock(String name, String cubeName, int id, String user) {
        IConnection connection = connection();
        if (!connection.supports(JocCapability.PLANNING)) {
            throw new OlapApiException(Status.NOT_IMPLEMENTED, "Locks are released with planning only (the embedded engine)");
        }
        IDatabase db = database(connection, name);
        com.proclos.joc.ICube cube = db.getCubeByName(cubeName);
        if (cube == null) {
            throw OlapApiException.notFound("Cube", cubeName);
        }
        if (cube.getLocks().stream().noneMatch(l -> l.id() == id)) {
            throw OlapApiException.notFound("Lock", cubeName + "/" + id);
        }
        planService().release(cube, id, user);
        return locks(name);
    }

    private static IDatabase database(IConnection connection, String name) {
        IDatabase db = connection.getDatabaseByName(name);
        if (db == null) {
            throw OlapApiException.notFound("Database", name);
        }
        return db;
    }

    private static void requireEmbedded(IConnection connection) {
        if (!connection.isEmbedded()) {
            throw new OlapApiException(Status.NOT_IMPLEMENTED, "Load and unload are for the embedded engine; a Palo or fluxolap server manages its own memory");
        }
    }

    static void load(String name) {
        IConnection connection = connection();
        requireEmbedded(connection);
        database(connection, name).load();
    }

    /** Why a database must not be unloaded now, or null. */
    static String refusal(IDatabase db, boolean force) {
        if (force || !db.isDirty()) {
            return null;
        }
        Instant lastWrite = db.getLastModified();
        if (lastWrite != null && lastWrite.isAfter(Instant.now().minus(WRITING))) {
            return "written " + Duration.between(lastWrite, Instant.now()).toSeconds() + " s ago and not saved yet: probably an ETL load is running "
                    + "(force=true unloads it anyway)";
        }
        return null;
    }

    /** Unloads one database (saved first when it has unsaved changes); 409 while it is being written, unless forced. */
    static void unload(String name, boolean force) {
        IConnection connection = connection();
        requireEmbedded(connection);
        IDatabase db = database(connection, name);
        String refused = refusal(db, force);
        if (refused != null) {
            throw OlapApiException.conflict("Database " + name + " " + refused);
        }
        try {
            db.unload();
        } catch (RuntimeException e) {
            // the engine keeps a database loaded while calls on it are in flight or writes keep arriving
            if (e.getMessage() != null && e.getMessage().contains(ENGINE_IN_USE)) {
                throw OlapApiException.conflict("Database " + name + " is in use (writes or reads in flight), not unloaded; try again");
            }
            throw e;
        }
    }

    /**
     * Unloads several: those named, or with {@code keepPreloaded} every loaded database except the preloaded ones. What is not loaded
     * is not listed (except a name asked for that doesn't exist, refused).
     */
    static UnloadResult unloadAll(Collection<String> names, boolean keepPreloaded, boolean force) {
        IConnection connection = connection();
        requireEmbedded(connection);
        Map<String, OlapEngineStatistics.Database> stats = statistics(connection);
        Set<String> preloaded = preloaded();
        List<String> unloaded = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        List<Refused> refused = new ArrayList<>();
        List<String> candidates = new ArrayList<>();
        if (names != null && !names.isEmpty()) {
            candidates.addAll(names);
        } else if (keepPreloaded) {
            for (IDatabase db : connection.getDatabases()) {
                candidates.add(db.getName());
            }
        } else {
            throw OlapApiException.badRequest("names or keepPreloaded=true is required");
        }
        for (String name : candidates) {
            IDatabase db = connection.getDatabaseByName(name);
            if (db == null) {
                refused.add(new Refused(name, "no such database"));
                continue;
            }
            OlapEngineStatistics.Database s = stats.get(name);
            if (s == null || !s.loaded() || DatabaseType.DATABASE_SYSTEM.equals(db.getType())) {
                continue;
            }
            if (keepPreloaded && preloaded.contains(name)) {
                kept.add(name);
                continue;
            }
            String why = refusal(db, force);
            if (why != null) {
                refused.add(new Refused(name, why));
                continue;
            }
            try {
                db.unload();
                unloaded.add(name);
            } catch (Exception e) {
                refused.add(new Refused(name, "unload failed: " + e.getMessage()));
            }
        }
        return new UnloadResult(unloaded, kept, refused);
    }

    // ---- management (as the OLAP explorer) ---------------------------------------------------------------------------------

    private static OlapTransferService transfers() {
        return Arc.container().instance(OlapTransferService.class).get();
    }

    private static DatabaseInfo info(String name) {
        return list().stream().filter(d -> d.name().equals(name)).findFirst().orElseThrow(() -> OlapApiException.notFound("Database", name));
    }

    /** The projects' OLAP connections whose database is {@code name} (a deleted database leaves them without one). */
    @SuppressWarnings("unchecked")
    static List<ConnectionUse> usedBy(EntityManager em, String name) {
        List<Object[]> rows = em.createNativeQuery("select p.name, c.name, p.active from component c join project p on p.id = c.project_id "
                + "where c.type = 'Olap' and c.xml_native::text like :db order by p.name, c.name").setParameter("db", "%<database>" + name + "</database>%")
                .getResultList();
        List<ConnectionUse> result = new ArrayList<>();
        for (Object[] r : rows) {
            result.add(new ConnectionUse((String) r[0], (String) r[1], Boolean.TRUE.equals(r[2])));
        }
        return result;
    }

    /** Sharing as the OLAP explorer shows it: shareable, private, or why it isn't shared. */
    static String sharing(IDatabase db) {
        OlapTransferService t = transfers();
        if (t.isTransferred(db.getName())) {
            return "transferred copy (not shared on)";
        }
        if (db.getType() != DatabaseType.DATABASE_NORMAL) {
            return "not shared (" + db.getType().name().replace("DATABASE_", "").toLowerCase() + " database)";
        }
        if (!OlapTransferService.available()) {
            return "not shared (copies need the embedded engine)";
        }
        return t.isPrivate(db.getName()) ? "private" : "shareable";
    }

    static DatabaseDetail detail(EntityManager em, String name) {
        IDatabase db = database(connection(), name);
        return new DatabaseDetail(info(name), sharing(db), usedBy(em, name));
    }

    private static String requireName(String name, String what) {
        if (name == null || name.isBlank()) {
            throw OlapApiException.badRequest(what + " is required");
        }
        String n = name.trim();
        if (n.startsWith("#") || n.contains("/")) {
            throw OlapApiException.badRequest(what + " must not start with # (system databases) or contain /");
        }
        return n;
    }

    private static IDatabase normal(IConnection connection, String name) {
        IDatabase db = database(connection, name);
        if (db.getType() != DatabaseType.DATABASE_NORMAL) {
            throw OlapApiException.conflict("Database " + name + " is a " + db.getType().name().replace("DATABASE_", "").toLowerCase()
                    + " database: it is managed by the engine");
        }
        return db;
    }

    static DatabaseInfo create(String name) {
        String n = requireName(name, "name");
        IConnection connection = connection();
        if (connection.getDatabaseByName(n) != null) {
            throw OlapApiException.conflict("Database " + n + " exists");
        }
        connection.addDatabase(n);
        return info(n);
    }

    /** Deletes a normal database; 409 while project connections name it, unless {@code force}. */
    static void delete(EntityManager em, String name, boolean force) {
        IConnection connection = connection();
        IDatabase db = normal(connection, name);
        List<ConnectionUse> uses = usedBy(em, name);
        if (!uses.isEmpty() && !force) {
            throw OlapApiException.conflict("Database " + name + " is named by " + uses.size() + " project connection(s) ("
                    + String.join(", ", uses.stream().map(u -> u.project() + "/" + u.connection()).toList())
                    + "); their loads would create it again. force=true deletes it anyway");
        }
        connection.removeDatabase(db);
        transfers().deleted(name);
    }

    /** A saved View or dashboard View on a cube, through a project's OLAP connection to the cube's database. */
    record ViewUse(long id, String name, String project, boolean dashboard) {
    }

    /** The Views and dashboard Views of the projects' OLAP connections to {@code database} that show {@code cube}. */
    @SuppressWarnings("unchecked")
    static List<ViewUse> viewsOf(EntityManager em, String database, String cube) {
        List<Object[]> rows = em.createNativeQuery("select v.id, v.name, p.name, v.dtype from component v join component c on c.id = v.connection_id "
                + "join project p on p.id = v.project_id where v.dtype in (101, 111) and v.type = :cube and c.type = 'Olap' "
                + "and c.xml_native::text like :db order by p.name, v.name").setParameter("cube", cube)
                .setParameter("db", "%<database>" + database + "</database>%").getResultList();
        List<ViewUse> result = new ArrayList<>();
        for (Object[] r : rows) {
            result.add(new ViewUse(((Number) r[0]).longValue(), (String) r[1], (String) r[2], ((Number) r[3]).intValue() == 111));
        }
        return result;
    }

    /** Deletes a normal cube of a normal database; 409 while Views show it, unless {@code force}. */
    static void deleteCube(EntityManager em, String database, String cubeName, boolean force) {
        deleteCube(normal(connection(), database), cubeName, () -> viewsOf(em, database, cubeName), force);
    }

    static void deleteCube(IDatabase db, String cubeName, Supplier<List<ViewUse>> viewsOfCube, boolean force) {
        ICube cube = db.getCubeByName(cubeName);
        if (cube == null) {
            throw OlapApiException.notFound("Cube", cubeName);
        }
        if (cube.getType() != CubeType.CUBE_NORMAL) {
            throw OlapApiException.conflict("Cube " + cubeName + " is a " + cube.getType().name().replace("CUBE_", "").toLowerCase()
                    + " cube: it is managed by the engine");
        }
        List<ViewUse> views = viewsOfCube.get();
        if (!views.isEmpty() && !force) {
            throw OlapApiException.conflict("Cube " + cubeName + " is shown by " + views.size() + " View(s) ("
                    + String.join(", ", views.stream().map(v -> v.project() + ": " + v.name() + " (" + v.id() + ")").toList())
                    + "); they would no longer open. force=true deletes it anyway");
        }
        db.removeCube(cube);
        db.save(true);
    }

    /** Deletes a normal dimension of a normal database; 409 while cubes use it (delete them first). */
    static void deleteDimension(String database, String dimensionName) {
        deleteDimension(normal(connection(), database), dimensionName);
    }

    static void deleteDimension(IDatabase db, String dimensionName) {
        IDimension dimension = db.getDimensionByName(dimensionName);
        if (dimension == null) {
            throw OlapApiException.notFound("Dimension", dimensionName);
        }
        if (dimension.getType() != DimensionType.DIMENSION_NORMAL) {
            throw OlapApiException.conflict("Dimension " + dimensionName + " is a " + dimension.getType().name().replace("DIMENSION_", "").toLowerCase()
                    + " dimension: it is managed by the engine");
        }
        List<String> cubes = Arrays.stream(db.getCubes(dimension)).filter(c -> c.getType() == CubeType.CUBE_NORMAL).map(ICube::getName).toList();
        if (!cubes.isEmpty()) {
            throw OlapApiException.conflict("Dimension " + dimensionName + " is used by the cube(s) " + String.join(", ", cubes)
                    + ": delete them first");
        }
        db.removeDimension(dimension);
        db.save(true);
    }

    static DatabaseInfo rename(String name, String newName) {
        String n = requireName(newName, "newName");
        IConnection connection = connection();
        normal(connection, name);
        if (connection.getDatabaseByName(n) != null) {
            throw OlapApiException.conflict("Database " + n + " exists");
        }
        connection.renameDatabase(name, n);
        transfers().renamed(name, n);
        return info(n);
    }

    static DatabaseInfo save(String name) {
        database(connection(), name).save(true);
        return info(name);
    }

    /** Compacts a cube ({@link ICube#compact}), an attribute cube too. */
    static DatabaseInfo compact(String name, String cubeName) {
        compact(connection(), name, cubeName);
        return info(name);
    }

    /** The two fluxolap drivers can, and only they have the statistics that show a cube's uncompacted cells; elsewhere compact does nothing. */
    static void compact(IConnection connection, String name, String cubeName) {
        if (!connection.supports(JocCapability.ENGINE_STATISTICS)) {
            throw new OlapApiException(Status.NOT_IMPLEMENTED, "Only fluxolap compacts cubes");
        }
        ICube cube = database(connection, name).getCubeByName(cubeName);
        if (cube == null) {
            throw OlapApiException.notFound("Cube", cubeName);
        }
        cube.compact();
    }

    /** Read-only and sharing ({@code null}: unchanged); as the explorer, sharing only for an own normal database. */
    static DatabaseDetail settings(EntityManager em, String name, Boolean readOnly, Boolean privateDatabase) {
        IConnection connection = connection();
        IDatabase db = database(connection, name);
        if (readOnly != null && db.isReadOnly() != readOnly) {
            db.setReadOnly(readOnly);
            if (db.isReadOnly() != readOnly) {
                throw new OlapApiException(Status.NOT_IMPLEMENTED, "This OLAP connection can't set a database " + (readOnly ? "read-only" : "read-write"));
            }
        }
        if (privateDatabase != null) {
            TransferResource.requireAvailable();
            OlapTransferService t = transfers();
            if (db.getType() != DatabaseType.DATABASE_NORMAL || t.isTransferred(name)) {
                throw OlapApiException.conflict("Sharing can be set only on an own normal database; " + name + " is " + sharing(db));
            }
            if (t.isPrivate(name) != privateDatabase) {
                t.setPrivate(name, privateDatabase);
            }
        }
        return detail(em, name);
    }
}
