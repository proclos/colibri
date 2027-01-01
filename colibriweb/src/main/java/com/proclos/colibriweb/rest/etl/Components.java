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

package com.proclos.colibriweb.rest.etl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.editors.etl.ComponentXmlModel;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Extract;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.ContextUtil;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.EntityManager;

/**
 * What the component editor does with a component, without JSF: parse and convert its XML, validate it within its
 * project, save, rename (with the references of its dependents), copy. The running system is touched only by a save.
 */
public final class Components {

    private Components() {
    }

    /** The XML of a request: parsed and converted to the current format; 400 if it is not XML. */
    static Element parse(String xml) {
        if (xml == null || xml.isBlank()) {
            throw EtlApiException.badRequest("the component's XML is required");
        }
        try {
            return new ConfigConverter().convert(XMLUtil.stringTojdom(xml));
        } catch (Exception e) {
            throw EtlApiException.badRequest("Not a valid component XML: " + e.getMessage());
        }
    }

    /**
     * Validates the configuration of a component within its project, as the component editor does: in a context of its
     * own that works on a copy of the project's configuration, with the check against the component's schema. 409 with
     * the validator's message if it is not valid.
     */
    static void validate(Locator loc, Element config) {
        try (IContext context = ContextUtil.createDefaultExecutionContext(loc.getRootName())) {
            ConfigManager manager = context.getConfigManager();
            manager.setValidateOnCreation(true);
            manager.getProjectManager().clear();
            manager.add(loc, config.clone());
            manager.validate(loc);
        } catch (EtlApiException e) {
            throw e;
        } catch (Exception e) {
            throw EtlApiException.conflict(List.of(e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    /**
     * Validates a whole project's XML, which need not exist: every component, all problems reported. Nothing of the
     * running system is touched.
     */
    static void validateProject(Locator loc, Element project) {
        List<String> errors = new ArrayList<>(NamingRules.duplicateComponents(project));
        ConfigManager manager;
        try {
            manager = ConfigManager.getInstance().spawnReadOnlyInstance(loc.getRootLocator());
            manager.setValidateOnCreation(true);
            manager.getProjectManager().clear();
            manager.add(loc, project);
        } catch (ConfigurationException e) {
            errors.add(e.getMessage());
            throw EtlApiException.conflict(errors);
        }
        for (String scope : List.of(ITypes.Connections, ITypes.Extracts, ITypes.Transforms, ITypes.Loads, ITypes.Jobs)) {
            Element components = project.getChild(scope);
            if (components == null) {
                continue;
            }
            for (Element component : components.getChildren()) {
                try {
                    manager.validate(loc.clone().add(scope).add(component.getAttributeValue("name")));
                } catch (Exception e) {
                    errors.add(e.getMessage());
                }
            }
        }
        if (!errors.isEmpty()) {
            throw EtlApiException.conflict(errors);
        }
    }

    /** Creates or replaces the component with the XML (already validated) and registers the project again; whether it is new. */
    static boolean save(EntityManager em, Project project, Scope scope, String name, Element config, ColibriUser user) {
        Element xml = config.clone();
        xml.setAttribute("name", name);
        project.getETLComponents().stream().filter(c -> c.getdType() == scope.dType && name.equals(c.getName())).forEach(UndoRecorder::touch);
        boolean created = project.getETLComponents().stream().noneMatch(c -> c.getdType() == scope.dType && name.equals(c.getName()));
        Component component = switch (scope) {
        case connections -> project.provide(project.getConnections(), name, new Connection(), em);
        case extracts -> project.provide(project.getExtracts(), name, new Extract(), em);
        case transforms -> project.provide(project.getTransforms(), name, new Transform(), em);
        case loads -> project.provide(project.getLoads(), name, new Load(), em);
        case jobs -> project.provide(project.getJobs(), name, new Job(), em);
        };
        component.setProject(project);
        if (!created) {
            component.getComponentXML(); // records the XML so far, which the save puts into the history (as when the editor shows it)
        }
        try {
            component.fromXml(xml, em);
        } catch (Exception e) {
            throw EtlApiException.conflict(List.of(e.getMessage()));
        }
        component.setModificator(user);
        if (created) {
            em.flush();
            UndoRecorder.created(component);
        }
        register(project);
        return created;
    }

    /** The project's ETL XML in the ConfigManager again, after a change. */
    public static void register(Project project) {
        try {
            ConfigManager.getInstance().add(Locator.parse(project.getName()), project.getETLXML());
        } catch (Exception e) {
            throw new EtlApiException(jakarta.ws.rs.core.Response.Status.INTERNAL_SERVER_ERROR,
                    "Project " + project.getName() + " cannot be registered: " + e.getMessage());
        }
    }

    /** Whether a name is taken in the component's name space (extracts and transforms share theirs). */
    static boolean nameTaken(EntityManager em, Project project, Scope scope, String name, Long exceptId) {
        Long count = em
                .createQuery("select count(c) from Component c where c.project.id = :project and c.dType in :types and lower(c.name) = :name and c.id <> :id",
                        Long.class)
                .setParameter("project", project.getId()).setParameter("types", scope.nameSpace()).setParameter("name", name.toLowerCase())
                .setParameter("id", exceptId != null ? exceptId : -1L).getSingleResult();
        return count > 0;
    }

    private static final java.util.regex.Pattern NOT_IN_NAMES = java.util.regex.Pattern.compile("[.&<>\"']");

    /** A component name as the editor allows it: not empty, without . & < > " ' */
    static String checkName(String name) {
        if (name == null || name.isBlank() || NOT_IN_NAMES.matcher(name).find()) {
            throw EtlApiException.badRequest("\"" + name + "\" is not a valid component name (not empty, none of . & < > \" ')");
        }
        return name.trim();
    }

    /** The direct dependents of a component (other components, not the project), as locators. */
    public static List<String> directDependents(Locator loc) throws Exception {
        List<String> result = new ArrayList<>();
        for (String dependent : ConfigManager.getInstance().getProject(loc.getRootName()).getDirectDependents(loc.toString(), false)) {
            Locator depLoc = Locator.parse(dependent);
            if (!depLoc.isRoot() && !depLoc.equals(loc)) {
                result.add(dependent);
            }
        }
        return result;
    }

    /**
     * Renames a component as the component editor does: optionally the references of its direct dependents first (fields
     * and script calls, see {@link ComponentXmlModel}), then the component with its stored XML. Nothing is changed if a
     * dependent cannot be updated. Returns the number of dependents updated.
     */
    static int rename(EtlRestSupport support, Project project, Scope scope, Component component, String newName, boolean updateReferences) throws Exception {
        EntityManager em = support.em();
        Locator loc = EtlRestSupport.locator(project.getName(), scope, component.getName());
        if (nameTaken(em, project, scope, newName, component.getId())) {
            throw EtlApiException.conflict("A component named " + newName + " exists already");
        }
        Map<Component, Element> dependents = new LinkedHashMap<>();
        if (updateReferences) {
            for (String dependent : ConfigManager.getInstance().getProject(loc.getRootName()).getDirectDependents(loc.toString(), false)) {
                Locator depLoc = Locator.parse(dependent);
                if (depLoc.isRoot()) {
                    continue;
                }
                while (depLoc.getPath().size() > 3) { // a function: its transform
                    depLoc.reduce();
                }
                if (ETLLocatorUtil.getComponentType(depLoc.getManager()) < 0) {
                    continue;
                }
                Component dep = support.component(project, Scope.of(depLoc.getManager()), depLoc.getName());
                if (dependents.containsKey(dep) || dep.equals(component)) {
                    continue;
                }
                try {
                    ComponentXmlModel model = new ComponentXmlModel(dep);
                    if (model.renameReference(loc, newName)) {
                        dependents.put(dep, model.getXml());
                    }
                } catch (Exception e) {
                    throw EtlApiException.conflict("References of " + depLoc + " cannot be updated: " + e.getMessage());
                }
            }
        }
        dependents.keySet().forEach(UndoRecorder::touch);
        UndoRecorder.touch(component);
        ColibriUser user = support.managedUser(); // stored as modificator
        for (Map.Entry<Component, Element> e : dependents.entrySet()) {
            e.getKey().fromXml(e.getValue(), em);
            e.getKey().setModificator(user);
        }
        Element xml = XMLUtil.stringTojdom(component.getComponentXML());
        xml.setAttribute("name", newName);
        component.fromXml(xml, em);
        component.setModificator(user);
        register(project);
        return dependents.size();
    }
}
