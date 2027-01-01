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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jdom2.Element;

import com.proclos.colibriweb.etl.documentation.EtlSecrets;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.etl.core.util.XMLUtil;

/**
 * What an AI model may save through the ETL MCP server (plan ai-mcp-integration §6.1, 2026-12-01). Modelling
 * starts from a project whose designer set up the connections: endpoints and credentials are entered in the ETL editor,
 * never through a model. So a model may write only the connections that name something of the installation itself
 * ({@code Olap} with its database, {@code ColibriDrill}), no job that carries an endpoint with credentials
 * ({@code RemoteJob}, {@code SyncJob}), and no secret of its own: a secret stays {@link EtlSecrets#HIDDEN} (the stored
 * value is kept) or is left out.
 */
final class EtlWritePolicy {

	/** Connection types a model may create or replace, with the options it may set. */
	static final String OLAP = Connection.OLAPCONNECTIONTYPE;
	static final String DRILL = "ColibriDrill";
	private static final Set<String> OLAP_OPTIONS = Set.of("database", "comment");
	private static final Set<String> DRILL_OPTIONS = Set.of("comment");

	/** Job types that hold an endpoint with credentials. */
	static final Set<String> JOBS_WITH_CREDENTIALS = Set.of("RemoteJob", "SyncJob");

	private static final String EDITOR = "a designer creates or changes it in the ETL editor";

	private EtlWritePolicy() {
	}

	/**
	 * Throws {@link IllegalArgumentException} with the reason when a model may not save this XML. {@code storedType}: the
	 * type of the component it replaces, null for a new one. Unparsable XML passes (the validation reports it).
	 */
	static void check(String scope, String xml, String storedType) {
		Element root;
		try {
			root = XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			return;
		}
		String type = root.getAttributeValue("type");
		if ("connections".equals(scope)) {
			if (storedType != null) {
				checkConnection(storedType);
			}
			checkConnection(type);
			Set<String> options = OLAP.equals(type) ? OLAP_OPTIONS : DRILL_OPTIONS;
			List<String> other = new ArrayList<>();
			for (Element c : root.getChildren()) {
				if (!options.contains(c.getName())) {
					other.add(c.getName());
				}
			}
			if (!other.isEmpty()) {
				throw new IllegalArgumentException("A connection of type " + type + " written through an AI client has only " + String.join(" and ", options.stream().sorted().toList())
						+ "; leave out " + String.join(", ", other) + " (outdated options of the legacy OLAP server or set in the ETL editor).");
			}
		} else if ("jobs".equals(scope)) {
			for (String t : new String[] { storedType, type }) {
				if (t != null && JOBS_WITH_CREDENTIALS.contains(t)) {
					throw new IllegalArgumentException("A " + t + " calls another server with credentials: it is not written through an AI client; " + EDITOR + ".");
				}
			}
			// 2026-12-01: "Always use executions"
			if (!root.getChildren("execution").isEmpty()) {
				throw new IllegalArgumentException("Put the job's steps into <executions>: <executions><execution type=\"load\" nameref=\"…\" /></executions>, "
						+ "not <execution> directly below <job>: that form is outdated, kept only for backward compatibility and to be removed.");
			}
		}
		List<String> literal = new ArrayList<>();
		collectLiteralSecrets(root, literal);
		if (!literal.isEmpty()) {
			throw new IllegalArgumentException("Secrets are not written through an AI client: " + String.join(", ", literal)
					+ ". Keep a stored secret as " + EtlSecrets.HIDDEN + " or leave the element out; a new secret is entered in the ETL editor.");
		}
	}

	private static void checkConnection(String type) {
		if (type == null) {
			throw new IllegalArgumentException("The connection needs its type: " + OLAP + " or " + DRILL + ".");
		}
		if (!OLAP.equals(type) && !DRILL.equals(type)) {
			String why = "ColibriModel".equals(type) ? "reads the application's own database (users, projects)" : "reaches a system outside the installation";
			throw new IllegalArgumentException("A connection of type " + type + " " + why + ": it is not written through an AI client; " + EDITOR
					+ ". Through an AI client: " + OLAP + " (a database of the installation's OLAP engine) and " + DRILL + ".");
		}
	}

	private static void collectLiteralSecrets(Element e, List<String> into) {
		if (EtlSecrets.isSecret(e) && !e.getTextTrim().isEmpty() && !EtlSecrets.HIDDEN.equals(e.getTextTrim())) {
			into.add(EtlSecrets.path(e));
		}
		for (Element c : e.getChildren()) {
			collectLiteralSecrets(c, into);
		}
	}

	/** The database an {@code Olap} connection's XML names, or null (another type, none given, unparsable). */
	static String olapDatabase(String xml) {
		try {
			Element root = XMLUtil.stringTojdom(xml);
			if (!OLAP.equals(root.getAttributeValue("type"))) {
				return null;
			}
			String db = root.getChildTextTrim("database");
			return db == null || db.isEmpty() ? null : db;
		} catch (Exception e) {
			return null;
		}
	}
}
