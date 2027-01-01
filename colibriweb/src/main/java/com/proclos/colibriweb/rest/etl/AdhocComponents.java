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

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.util.ContextUtil;
import com.proclos.etl.components.connection.FileConnection;
import com.proclos.etl.components.extract.SQLExtract;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.IExecutable;

/**
 * A component of a data read that is not stored (ETL API {@code /adhoc/data}): an extract or a transform given as XML, or a
 * relational extract made of a connection and a query. It exists only in a context of its own, which holds a copy of the
 * project's configuration (as the validation of a component works, {@link Components#validate}); the execution's context is
 * derived from it. Nothing reaches the project, its history or the global configuration; the context is closed after the read.
 */
final class AdhocComponents {

    /** The prefix of the generated name: executions of ad-hoc reads are listed under it. */
    static final String NAME_PREFIX = "adhoc_";

    /** The component, where it is, and the context that holds it (to be closed after the read). */
    record Adhoc(Locator locator, IContext context) {
    }

    private AdhocComponents() {
    }

    /** The component's XML of a request, with a generated name; 400 for a request that gives none, both, or a load or job. */
    static Element config(EtlPayloads.AdhocDataRequest request) {
        boolean byXml = request.xml != null && !request.xml.isBlank();
        boolean byQuery = request.query != null && !request.query.isBlank();
        if (byXml == (byQuery || (request.connection != null && !request.connection.isBlank()))) {
            throw EtlApiException.badRequest("either xml, or connection and query");
        }
        Element config;
        if (byXml) {
            config = Components.parse(request.xml);
            if (!"extract".equals(config.getName()) && !"transform".equals(config.getName())) {
                throw EtlApiException.badRequest("xml: an extract or a transform (not <" + config.getName() + ">: loads and jobs write)");
            }
        } else {
            if (request.connection == null || request.connection.isBlank() || !byQuery) {
                throw EtlApiException.badRequest("connection and query are both required");
            }
            config = new Element("extract");
            config.setAttribute("type", "Relational");
            config.addContent(new Element("connection").setAttribute("nameref", request.connection.trim()));
            config.addContent(new Element("query").addContent(XMLUtil.cdata(request.query)));
        }
        config.setAttribute("name", NAME_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        return config;
    }

    /**
     * The component registered in a context of its own of the project, validated as the editor validates (409 with the
     * validator's message), and an extract's query checked as a read (400) with the request's variables put in. The context
     * must be closed by the caller once the read has ended; on a failure here it is closed already.
     */
    static Adhoc prepare(String project, Element config, Map<String, String> variables) {
        // a component copied from a project file carries tags and active, which the component schemas don't know:
        // removed as the restore and the project validation do
        config = config.clone();
        for (String attribute : List.of("tags", "active")) {
            config.removeAttribute(attribute);
        }
        Scope scope = "extract".equals(config.getName()) ? Scope.extracts : Scope.transforms;
        Locator loc = EtlRestSupport.locator(project, scope, config.getAttributeValue("name"));
        IContext context = null;
        try {
            context = ContextUtil.createDefaultExecutionContext(project);
            Element query = "extract".equals(config.getName()) ? config.getChild("query") : null;
            // SQL: a relational extract's query, or any query that is text (an OLAP extract's query holds elements)
            boolean sql = query != null && ("Relational".equalsIgnoreCase(config.getAttributeValue("type"))
                    || (query.getChildren().isEmpty() && !query.getTextTrim().isEmpty()));
            if (sql) {
                Properties values = new Properties();
                values.putAll(context.getVariables());
                values.putAll(Executions.properties(variables)); // the request's values win, as in the execution
                ReadOnlySql.check(new ConfigResolver().resolve(query.getText(), values));
            }
            ConfigManager manager = context.getConfigManager();
            manager.setValidateOnCreation(true);
            manager.getProjectManager().clear();
            manager.add(loc, config.clone());
            try {
                manager.validate(loc);
            } catch (Exception e) {
                throw EtlApiException.conflict(List.of(e.getMessage() != null ? e.getMessage() : e.toString()));
            }
            manager.getProjectManager().clear(); // the execution's context makes its components anew
            return new Adhoc(loc, context);
        } catch (RuntimeException e) {
            close(context);
            throw e;
        } catch (Exception e) {
            close(context);
            throw EtlApiException.conflict(List.of(e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    /** Before the read: every database session of a relational extract's connection only reads ({@code IRelationalConnection.setReadOnlySession}). */
    static void readOnly(IExecutable executable) {
        if (executable instanceof SQLExtract sql) {
            try {
                if (!(sql.getConnection() instanceof FileConnection)) {
                    sql.getConnection().setReadOnlySession(true);
                }
            } catch (Exception e) {
                // the read reports a connection that cannot be resolved itself
            }
        }
    }

    static void close(IContext context) {
        if (context != null) {
            try {
                context.close();
            } catch (Exception e) {
                // nothing left to do
            }
        }
    }
}
