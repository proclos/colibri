package com.proclos.colibriweb.rest.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;

/**
 * Who may only view in the ETL scope reads what is stored, as in the ETL UI: a component of their own, an SQL query of their
 * own and their own values of variables need the manage permission, since a script in them would run on the server.
 */
class UnsavedComponentRightsTest {

	private static class Refused extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Refused(String action) {
			super(action);
		}
	}

	private static class Reached extends RuntimeException {
		private static final long serialVersionUID = 1L;
	}

	/** A caller with the view permission only; any use of a project means the checks let the call pass. */
	private static final EtlRestSupport VIEWER = new EtlRestSupport() {
		@Override
		public void requirePermission(String action) {
			if (!Security.VIEW.equals(action)) {
				throw new Refused(action);
			}
		}

		@Override
		public com.proclos.colibriweb.entity.etl.Project project(String name) {
			throw new Reached();
		}
	};

	private static final String TRANSFORM = "<transform name=\"t\" type=\"Field\"/>";

	private final DataResource data = new DataResource();
	private final ComponentResource components = new ComponentResource();
	private final ProjectResource projects = new ProjectResource();

	UnsavedComponentRightsTest() {
		data.support = VIEWER;
		components.support = VIEWER;
		projects.support = VIEWER;
	}

	@Test
	void unsavedComponentsAndQueries() {
		EtlPayloads.AdhocDataRequest xml = new EtlPayloads.AdhocDataRequest();
		xml.xml = TRANSFORM;
		refused(() -> data.adhocData("p", xml));
		refused(() -> data.readRows("p", null, null, xml, null, 10, 10, null));
		EtlPayloads.AdhocDataRequest query = new EtlPayloads.AdhocDataRequest();
		query.connection = "c";
		query.query = "select 1";
		refused(() -> data.adhocData("p", query));
	}

	@Test
	void ownValuesOfVariables() {
		Map<String, String> variables = Map.of("year", "2026; drop table x");
		EtlPayloads.DataRequest read = new EtlPayloads.DataRequest();
		read.variables = variables;
		refused(() -> data.data("p", "extracts", "e", read));
		EtlPayloads.RunRequest run = new EtlPayloads.RunRequest();
		run.variables = variables;
		refused(() -> data.metadata("p", "connections", "c", run));
		refused(() -> data.outputs("p", "extracts", "e", run));
		refused(() -> data.test("p", "connections", "c", run));
		refused(() -> data.readRows("p", "extracts", "e", null, variables, 10, 10, null));
	}

	@Test
	void validatingXml() {
		// the stored component may be validated, a given one not; the project is looked up first
		ComponentResource withProject = new ComponentResource();
		withProject.support = new EtlRestSupport() {
			@Override
			public void requirePermission(String action) {
				VIEWER.requirePermission(action);
			}

			@Override
			public com.proclos.colibriweb.entity.etl.Project project(String name) {
				return null;
			}
		};
		refused(() -> withProject.validate("p", "transforms", "t", TRANSFORM));
		refused(() -> projects.validate("p", "<project name=\"p\"/>"));
	}

	private static void refused(Executable call) {
		assertEquals(Security.MANAGE, assertThrows(Refused.class, call).getMessage());
	}
}
