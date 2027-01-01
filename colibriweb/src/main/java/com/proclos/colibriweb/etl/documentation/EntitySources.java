package com.proclos.colibriweb.etl.documentation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;

import javax.swing.SwingConstants;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.svg.GraphManager;

import io.quarkus.logging.Log;
import jakarta.persistence.EntityManager;

/**
 * The {@link DocumentationBuilder.Sources} of the application: projects from the database, the ETL scope's access check
 * for the caller, the flow graphs from etlcore's {@link GraphManager} (as the UI draws them, node links to the document's
 * sections), the components that don't validate from etlcore's project.
 */
public class EntitySources implements DocumentationBuilder.Sources {

    private final EntityManager em;
    private final ColibriUser user;
    private final ColibriScope scope;
    private final Consumer<Project> register;

    /** register: puts a project into etlcore's ConfigManager when it is not there yet ({@code EtlRestSupport.register}). */
    public EntitySources(EntityManager em, ColibriUser user, ColibriScope scope, Consumer<Project> register) {
        this.em = em;
        this.user = user;
        this.scope = scope;
        this.register = register;
    }

    @Override
    public Project project(String name) {
        List<Project> found = em.createQuery("from Project where name = :name", Project.class).setParameter("name", name).getResultList();
        return found.isEmpty() ? null : found.get(0);
    }

    @Override
    public boolean readable(Project project) {
        return AccessUtil.hasAccess(user, project, scope);
    }

    @Override
    public String graph(Project project, String locator) {
        try {
            register.accept(project);
            IProject etl = ConfigManager.getInstance().getProject(project.getName());
            Properties properties = new Properties();
            properties.setProperty("viewType", Locator.parse(locator).isRoot() ? "all" : "dependencies");
            properties.setProperty("orientation", String.valueOf(SwingConstants.NORTH));
            properties.setProperty("linkPrefix", "#");
            return GraphManager.getInstance().getSVG(etl, locator, properties);
        } catch (Exception e) {
            Log.warn("Documentation: flow graph of " + locator + " failed: " + e.getMessage());
            return null;
        }
    }

    @Override
    public List<String> invalidComponents(Project project) {
        List<String> result = new ArrayList<>();
        try {
            register.accept(project);
            for (Locator l : ConfigManager.getInstance().getProject(project.getName()).initProjectComponents()) {
                result.add(l.toString());
            }
        } catch (Exception e) {
            Log.warn("Documentation: validation of project " + project.getName() + " failed: " + e.getMessage());
        }
        return result;
    }

    /**
     * Two queries: the active external jobs of the active projects with their target read from the XML (the execution
     * directly or within executions), then the variables of the projects whose target uses one.
     */
    @Override
    public List<DocumentationBuilder.ExternalCall> externalCalls() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("select p.id, p.name, c.name, (xpath('/job/project/text()', c.xml_native))[1]::text, "
                + "(xpath('/job/execution/@nameref | /job/executions/execution/@nameref', c.xml_native))[1]::text "
                + "from component c join project p on p.id = c.project_id where c.type = 'ExternalJob' and c.active and p.active").getResultList();
        Map<Long, Properties> variables = new HashMap<>();
        for (Object[] row : rows) {
            if (row[3] != null && row[3].toString().contains("${")) {
                variables.put(((Number) row[0]).longValue(), new Properties());
            }
        }
        if (!variables.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Object[]> values = em.createNativeQuery("select pv.project_id, v.name, v.value from project_variable pv join variable v on v.id = pv.variables_id "
                    + "where pv.project_id in (:ids) and v.name is not null and v.value is not null").setParameter("ids", variables.keySet()).getResultList();
            for (Object[] v : values) {
                variables.get(((Number) v[0]).longValue()).setProperty(v[1].toString(), v[2].toString());
            }
        }
        List<DocumentationBuilder.ExternalCall> result = new ArrayList<>();
        for (Object[] row : rows) {
            result.add(new DocumentationBuilder.ExternalCall((String) row[1], (String) row[2], row[3] != null ? row[3].toString().trim() : null,
                    (String) row[4], variables.get(((Number) row[0]).longValue())));
        }
        return result;
    }
}
