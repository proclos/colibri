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

package com.proclos.colibriweb.mcp;

import static com.proclos.colibriweb.mcp.ToolSupport.*;

import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.etl.documentation.EtlSecrets;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.etl.ExecutionAnalysis;
import com.proclos.colibriweb.rest.etl.EtlRestSupport;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.component.Locator;

import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.narayana.jta.QuarkusTransaction;

/** Helpers of the ETL server's tools ({@link EtlMcpTools}, {@link EtlDesignTools}, {@link EtlWriteTools}, {@link EtlRunTools}). */
final class EtlTools {

	private EtlTools() {
	}

	/** The XML with the stored component's secrets where it says (hidden); in the caller's transaction. */
	static String withSecrets(EtlRestSupport support, String project, String scope, String name, String xml) {
		if (xml == null || !xml.contains(EtlSecrets.HIDDEN)) {
			return xml;
		}
		Project p = call(() -> support.project(project));
		var stored = blank(scope) || blank(name) ? null : support.findComponent(p, scope(scope), name);
		return withSecrets(xml, stored != null ? stored.getComponentXML() : null);
	}

	/** The XML with the secrets of {@code storedXml} (null: none stored) where it says (hidden). */
	static String withSecrets(String xml, String storedXml) {
		try {
			return EtlSecrets.restore(xml, storedXml);
		} catch (IllegalArgumentException e) {
			throw new ToolCallException(e.getMessage());
		}
	}

	/** {@link #withSecrets} for a tool that runs without a transaction. */
	static String withSecretsTx(EtlRestSupport support, String project, String scope, String name, String xml) {
		return QuarkusTransaction.requiringNew().call(() -> withSecrets(support, project, scope, name, xml));
	}

	static String executionLine(EtlPayloads.Execution e) {
		return ExecutionAnalysis.line(e);
	}

	static String list(List<EtlPayloads.Dependency> deps) {
		List<String> all = components(deps);
		return all.isEmpty() ? "nothing" : String.join(", ", all);
	}

	/** The components the dependencies name, without the project itself (the dependents of a component include its project). */
	static List<String> components(List<EtlPayloads.Dependency> deps) {
		List<String> all = new ArrayList<>();
		deps.forEach(d -> {
			if (d.components != null) {
				for (String c : d.components) {
					if (!isProject(c) && !c.equals(d.component)) {
						all.add(c);
					}
				}
			}
		});
		return all;
	}

	static boolean isProject(String locator) {
		try {
			return Locator.parse(locator).isRoot();
		} catch (Exception e) {
			return false;
		}
	}

	static String page(String scope) {
		return switch (scope == null ? "" : scope.trim()) {
		case "connections" -> "connections";
		case "extracts" -> "extracts";
		case "transforms" -> "transforms";
		case "loads" -> "loads";
		case "jobs" -> "jobs";
		default -> "README";
		};
	}

	static Scope scope(String scope) {
		return call(() -> Scope.of(scope == null ? null : scope.trim()));
	}
}
