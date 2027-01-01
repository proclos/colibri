package com.proclos.colibriweb.rest.etl;

import java.util.ArrayList;
import com.proclos.colibriweb.system.Security;
import java.util.List;
import java.util.Objects;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.UserFavorit;
import com.proclos.colibriweb.entity.olap.UserSetting;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.util.Downloads;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * What the {@code colibri} database holds beyond the project files and the portal backup, for moving an installation
 * project by project (2026-10, production-cutover.md §0): the groups' files (portal downloads and views' export
 * templates) and the users' own settings and favourites. Objects are named, not given by id: favourites by project and
 * name, a dashboard filter setting by its dashboard, the portal's default group by name. Order on a new installation:
 * portal backup (the groups), group files, projects (a view's export template is resolved by group and file name),
 * user data.
 */
@Transactional
@Path("/api/etl")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL user data")
public class UserDataResource {

    /** the setting keys whose id this API translates, see PortalModule and DashboardEditor */
    private static final String DEFAULT_GROUP_KEY = "Producer-Default-Producer";
    private static final String FILTER_PREFIX = "Dashboard-Filter-";

    @Inject
    EtlRestSupport support;

    @GET
    @Path("/group-files")
    @Operation(summary = "List the group files", description = "Without content; templateOf names the views that use a file as export template.")
    public List<EtlPayloads.GroupFile> listFiles() {
        support.requirePermission(Security.ADMIN);
        List<UserFile> files = support.em().createQuery("from UserFile f left join fetch f.group order by f.id", UserFile.class).getResultList();
        List<EtlPayloads.GroupFile> result = new ArrayList<>();
        for (UserFile f : files) {
            EtlPayloads.GroupFile dto = fileDto(f);
            dto.templateOf = support.em()
                    .createQuery("select v.project.name || '/' || v.name from View v where v.exportTemplateId = :id order by 1", String.class)
                    .setParameter("id", f.getId()).getResultList();
            result.add(dto);
        }
        return result;
    }

    @GET
    @Path("/group-files/{id}/content")
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    @Operation(summary = "A group file's content")
    public Response fileContent(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN);
        UserFile f = support.em().find(UserFile.class, id);
        if (f == null) {
            throw EtlApiException.notFound("Group file", String.valueOf(id));
        }
        return Response.ok(f.getData()).header("Content-Disposition", Downloads.attachment(f.getFileName())).build();
    }

    @PUT
    @Path("/group-files/content")
    @Consumes({ MediaType.APPLICATION_OCTET_STREAM, "application/zip", "application/pdf", "*/*" })
    @Operation(summary = "Store a group file", description = "group (a name; left out = a file without group) and fileName required. A file of the "
            + "same group, name and size is replaced (200), otherwise one is added (201): a group may hold two files of one name, and a transfer "
            + "run twice adds nothing.")
    public Response putFile(@QueryParam("group") String groupName, @QueryParam("fileName") String fileName, byte[] data) {
        support.requirePermission(Security.ADMIN);
        if (fileName == null || fileName.isBlank()) {
            throw EtlApiException.badRequest("fileName is required");
        }
        if (data == null) {
            data = new byte[0];
        }
        ColibriGroup group = null;
        if (groupName != null && !groupName.isBlank()) {
            group = support.em().createQuery("from ColibriGroup g where g.name = :name", ColibriGroup.class).setParameter("name", groupName)
                    .getResultStream().findFirst().orElseThrow(() -> EtlApiException.notFound("Group", groupName));
        }
        long size = data.length;
        var query = support.em()
                .createQuery("from UserFile f where f.fileName = :name and f.size = :size and " + (group != null ? "f.group = :group" : "f.group is null"),
                        UserFile.class)
                .setParameter("name", fileName).setParameter("size", size);
        if (group != null) {
            query.setParameter("group", group);
        }
        UserFile file = query.getResultStream().findFirst().orElse(null);
        boolean created = file == null;
        if (created) {
            file = new UserFile();
            file.setFileName(fileName);
            file.setGroup(group);
        }
        file.setData(data);
        file.setSize(size);
        support.stamp(file);
        if (created) {
            support.em().persist(file);
        }
        support.em().flush();
        return Response.status(created ? Response.Status.CREATED : Response.Status.OK).entity(fileDto(file)).build();
    }

    @GET
    @Path("/user-data")
    @Operation(summary = "The users' settings and favourites", description = "Every user who has any, by username; ids written as names.")
    public List<EtlPayloads.UserData> getUserData() {
        support.requirePermission(Security.ADMIN);
        List<ColibriUser> users = support.em().createQuery("select distinct u from ColibriUser u where u.id in (select s.user.id from UserSetting s) "
                + "or u.id in (select f.user.id from UserFavorit f) order by u.username", ColibriUser.class).getResultList();
        List<EtlPayloads.UserData> result = new ArrayList<>();
        for (ColibriUser user : users) {
            EtlPayloads.UserData data = new EtlPayloads.UserData();
            data.username = user.getUsername();
            data.settings = new ArrayList<>();
            for (UserSetting s : support.em().createQuery("from UserSetting s where s.user = :user order by s.id", UserSetting.class).setParameter("user", user)
                    .getResultList()) {
                data.settings.add(settingDto(s));
            }
            data.favourites = new ArrayList<>();
            for (UserFavorit f : support.em().createQuery("from UserFavorit f where f.user = :user order by f.id", UserFavorit.class).setParameter("user", user)
                    .getResultList()) {
                EtlPayloads.UserFavourite dto = favouriteDto(f);
                if (dto != null) { // a favourite of a deleted object is dropped, as the lists do
                    data.favourites.add(dto);
                }
            }
            result.add(data);
        }
        return result;
    }

    @PUT
    @Path("/user-data")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Import users' settings and favourites", description = "Per user (found by username ignoring case, created as a login would "
            + "if missing; the login brings groups and roles): the settings and favourites are replaced by the given ones. Settings and favourites "
            + "whose object this installation lacks are left out and listed in unresolved.")
    public EtlPayloads.UserDataResult putUserData(List<EtlPayloads.UserData> body) {
        support.requirePermission(Security.ADMIN);
        if (body == null) {
            throw EtlApiException.badRequest("a list of users is required");
        }
        EtlPayloads.UserDataResult result = new EtlPayloads.UserDataResult();
        result.unresolved = new ArrayList<>();
        for (EtlPayloads.UserData data : body) {
            if (data.username == null || data.username.isBlank()) {
                throw EtlApiException.badRequest("each user needs a username");
            }
            ColibriUser user = ColibriUser.findByUsername(support.em(), data.username);
            if (user == null) {
                user = new ColibriUser();
                user.setUsername(data.username);
                user.setEnabled(true);
                user.setUpdateUsers(false); // as UserSessionProvider.createUser: no creator/modificator
                support.em().persist(user);
                result.createdUsers++;
            }
            result.users++;
            support.em().createQuery("delete from UserSetting s where s.user = :user").setParameter("user", user).executeUpdate();
            support.em().createQuery("delete from UserFavorit f where f.user = :user").setParameter("user", user).executeUpdate();
            for (EtlPayloads.UserSetting s : data.settings != null ? data.settings : List.<EtlPayloads.UserSetting> of()) {
                UserSetting setting = toSetting(s, user, result.unresolved);
                if (setting != null) {
                    support.em().persist(setting);
                    result.settings++;
                }
            }
            for (EtlPayloads.UserFavourite f : data.favourites != null ? data.favourites : List.<EtlPayloads.UserFavourite> of()) {
                UserFavorit favourite = toFavourite(f, user, result.unresolved);
                if (favourite != null) {
                    support.em().persist(favourite);
                    result.favourites++;
                }
            }
        }
        support.em().flush();
        return result;
    }

    @GET
    @Path("/user-data/{username}")
    @Operation(summary = "One user's settings and favourites", description = "The user found by username ignoring case; ids written as names.")
    public EtlPayloads.UserData getOneUserData(@PathParam("username") String username) {
        support.requirePermission(Security.ADMIN);
        ColibriUser user = requireUser(username);
        EtlPayloads.UserData data = new EtlPayloads.UserData();
        data.username = user.getUsername();
        data.settings = new ArrayList<>();
        for (UserSetting s : support.em().createQuery("from UserSetting s where s.user = :user order by s.id", UserSetting.class).setParameter("user", user)
                .getResultList()) {
            data.settings.add(settingDto(s));
        }
        data.favourites = new ArrayList<>();
        for (UserFavorit f : favourites(user)) {
            EtlPayloads.UserFavourite dto = favouriteDto(f);
            if (dto != null) {
                data.favourites.add(dto);
            }
        }
        return data;
    }

    @POST
    @Path("/user-data/{username}/favourites")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Add one favourite of a user", description = "kind (Project, View, Dashboard, Job, …) and name required, project for all but "
            + "a project, componentType to tell components of one name apart. The user's other favourites and settings stay. 201 when added, 200 when "
            + "it was a favourite already, 404 when the user or the object is unknown. An open web session shows it after its next login.")
    public Response addFavourite(@PathParam("username") String username, EtlPayloads.UserFavourite body) {
        support.requirePermission(Security.ADMIN);
        requireFavourite(body);
        ColibriUser user = requireUser(username);
        List<String> unresolved = new ArrayList<>();
        UserFavorit favourite = toFavourite(body, user, unresolved);
        if (favourite == null) {
            throw EtlApiException.notFound("Favourite object", String.join("; ", unresolved));
        }
        UserFavorit existing = favourites(user).stream()
                .filter(f -> Objects.equals(f.getFavId(), favourite.getFavId()) && Objects.equals(f.getClazz(), favourite.getClazz())).findFirst().orElse(null);
        if (existing != null) {
            return Response.ok(favouriteDto(existing)).build();
        }
        support.em().persist(favourite);
        support.em().flush();
        return Response.status(Response.Status.CREATED).entity(favouriteDto(favourite)).build();
    }

    @DELETE
    @Path("/user-data/{username}/favourites")
    @Operation(summary = "Remove one favourite of a user", description = "The favourite named by the query parameters kind, project (not for a project), "
            + "name and optionally componentType, as the add takes them. The user's other favourites and settings stay. 204, or 404 when the user has no "
            + "such favourite.")
    public Response removeFavourite(@PathParam("username") String username, @QueryParam("kind") String kind, @QueryParam("project") String project,
            @QueryParam("name") String name, @QueryParam("componentType") Integer componentType) {
        support.requirePermission(Security.ADMIN);
        EtlPayloads.UserFavourite wanted = new EtlPayloads.UserFavourite();
        wanted.kind = kind;
        wanted.project = project;
        wanted.name = name;
        wanted.componentType = componentType;
        requireFavourite(wanted);
        ColibriUser user = requireUser(username);
        List<UserFavorit> matching = new ArrayList<>();
        for (UserFavorit f : favourites(user)) {
            EtlPayloads.UserFavourite dto = favouriteDto(f);
            if (dto != null && kind.equals(dto.kind) && name.equals(dto.name) && ("Project".equals(kind) || Objects.equals(project, dto.project))
                    && (componentType == null || componentType.equals(dto.componentType))) {
                matching.add(f);
            }
        }
        if (matching.isEmpty()) {
            throw EtlApiException.notFound("Favourite", username + ": " + kind + " " + (project != null ? project + "/" : "") + name);
        }
        matching.forEach(support.em()::remove);
        support.em().flush();
        return Response.noContent().build();
    }

    private ColibriUser requireUser(String username) {
        ColibriUser user = ColibriUser.findByUsername(support.em(), username);
        if (user == null) {
            throw EtlApiException.notFound("User", username);
        }
        return user;
    }

    private static void requireFavourite(EtlPayloads.UserFavourite f) {
        if (f == null || f.kind == null || f.kind.isBlank() || f.name == null || f.name.isBlank()) {
            throw EtlApiException.badRequest("kind and name are required");
        }
        if (!"Project".equals(f.kind) && (f.project == null || f.project.isBlank())) {
            throw EtlApiException.badRequest("project is required for a favourite of kind " + f.kind);
        }
    }

    private List<UserFavorit> favourites(ColibriUser user) {
        return support.em().createQuery("from UserFavorit f where f.user = :user order by f.id", UserFavorit.class).setParameter("user", user).getResultList();
    }

    private static EtlPayloads.GroupFile fileDto(UserFile f) {
        EtlPayloads.GroupFile dto = new EtlPayloads.GroupFile();
        dto.id = f.getId();
        dto.group = f.getGroup() != null ? f.getGroup().getName() : null;
        dto.fileName = f.getFileName();
        dto.size = f.getSize();
        dto.modified = f.getModificationDate();
        return dto;
    }

    private EtlPayloads.UserSetting settingDto(UserSetting s) {
        EtlPayloads.UserSetting dto = new EtlPayloads.UserSetting();
        dto.key = s.getSetId();
        dto.value = s.getSetValue();
        if (DEFAULT_GROUP_KEY.equals(s.getSetId()) && s.getSetValue() != null && s.getSetValue().matches("\\d+")) {
            ColibriGroup g = support.em().find(ColibriGroup.class, Long.valueOf(s.getSetValue()));
            if (g != null) {
                dto.value = null;
                dto.valueGroup = g.getName();
            }
        } else if (s.getSetId() != null && s.getSetId().startsWith(FILTER_PREFIX)) {
            // Dashboard-Filter-<dashboard id>-<group>-<dimension>: the key without the id, the dashboard by project and name
            String rest = s.getSetId().substring(FILTER_PREFIX.length());
            int dash = rest.indexOf('-');
            if (dash > 0 && rest.substring(0, dash).matches("\\d+")) {
                Dashboard d = support.em().find(Dashboard.class, Long.valueOf(rest.substring(0, dash)));
                if (d != null && d.getProject() != null) {
                    dto.key = rest.substring(dash);
                    dto.dashboardProject = d.getProject().getName();
                    dto.dashboard = d.getName();
                }
            }
        }
        return dto;
    }

    private UserSetting toSetting(EtlPayloads.UserSetting s, ColibriUser user, List<String> unresolved) {
        String key = s.key;
        String value = s.value;
        if (s.dashboard != null) {
            Dashboard d = support.em().createQuery("from Dashboard d where d.project.name = :project and d.name = :name order by d.id", Dashboard.class)
                    .setParameter("project", s.dashboardProject).setParameter("name", s.dashboard).getResultStream().findFirst().orElse(null);
            if (d == null) {
                unresolved.add(user.getUsername() + ": setting " + s.key + " of dashboard " + s.dashboardProject + "/" + s.dashboard);
                return null;
            }
            key = FILTER_PREFIX + d.getId() + s.key;
        }
        if (s.valueGroup != null) {
            ColibriGroup g = support.em().createQuery("from ColibriGroup g where g.name = :name", ColibriGroup.class).setParameter("name", s.valueGroup)
                    .getResultStream().findFirst().orElse(null);
            if (g == null) {
                unresolved.add(user.getUsername() + ": setting " + s.key + " names group " + s.valueGroup);
                return null;
            }
            value = String.valueOf(g.getId());
        }
        UserSetting setting = new UserSetting();
        setting.setUser(user);
        setting.setSetId(key);
        setting.setSetValue(value);
        support.stamp(setting);
        return setting;
    }

    private EtlPayloads.UserFavourite favouriteDto(UserFavorit f) {
        EtlPayloads.UserFavourite dto = new EtlPayloads.UserFavourite();
        dto.kind = f.getClazz();
        dto.type = f.getType();
        dto.sortOrder = f.getSortOrder();
        if (f.getFavId() == null || f.getClazz() == null) {
            return null;
        }
        if ("Project".equals(f.getClazz())) {
            Project p = support.em().find(Project.class, f.getFavId());
            if (p == null) {
                return null;
            }
            dto.name = p.getName();
        } else if ("Dashboard".equalsIgnoreCase(f.getClazz())) {
            Dashboard d = support.em().find(Dashboard.class, f.getFavId());
            if (d == null || d.getProject() == null) {
                return null;
            }
            dto.project = d.getProject().getName();
            dto.name = d.getName();
        } else {
            Component c = support.em().find(Component.class, f.getFavId());
            if (c == null || c.getProject() == null) {
                return null;
            }
            dto.project = c.getProject().getName();
            dto.name = c.getName();
            dto.componentType = c.getdType();
        }
        return dto;
    }

    private UserFavorit toFavourite(EtlPayloads.UserFavourite f, ColibriUser user, List<String> unresolved) {
        Long id;
        if ("Project".equals(f.kind)) {
            id = support.em().createQuery("select p.id from Project p where p.name = :name", Long.class).setParameter("name", f.name).getResultStream()
                    .findFirst().orElse(null);
        } else if ("Dashboard".equalsIgnoreCase(f.kind)) {
            id = support.em().createQuery("select d.id from Dashboard d where d.project.name = :project and d.name = :name order by d.id", Long.class)
                    .setParameter("project", f.project).setParameter("name", f.name).getResultStream().findFirst().orElse(null);
        } else {
            var query = support.em()
                    .createQuery("select c.id from Component c where c.project.name = :project and c.name = :name"
                            + (f.componentType != null ? " and c.dType = :type" : "") + " order by c.id", Long.class)
                    .setParameter("project", f.project).setParameter("name", f.name);
            if (f.componentType != null) {
                query.setParameter("type", f.componentType);
            }
            id = query.getResultStream().findFirst().orElse(null);
        }
        if (id == null) {
            unresolved.add(user.getUsername() + ": favourite " + f.kind + " " + (f.project != null ? f.project + "/" : "") + f.name);
            return null;
        }
        UserFavorit favourite = new UserFavorit(user, id);
        favourite.setClazz(f.kind);
        favourite.setType(f.type);
        favourite.setSortOrder(f.sortOrder);
        support.stamp(favourite);
        return favourite;
    }
}
