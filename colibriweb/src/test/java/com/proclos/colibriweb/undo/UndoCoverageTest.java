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

package com.proclos.colibriweb.undo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.etl.ComponentResource;
import com.proclos.colibriweb.rest.olap.ViewResource;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;

/**
 * Every writing request of the ETL and OLAP API is either recorded for undo ({@code ApplicationUndoTest} does and undoes
 * them) or named here with the reason why not: a new one has to be decided.
 */
class UndoCoverageTest {

	private static final Set<String> RECORDED = Set.of(
			"etl.ComponentResource: changeSteps copy delete patch putJson putXml rename restore",
			"etl.JobScheduleResource: put",
			"etl.ProjectResource: rename update",
			"etl.ProjectVariableResource: delete put",
			"olap.CellFormatResource: create",
			"olap.DashboardResource: addView addWidget changeAccess changeDashboard changeWidget copyDashboard createDashboard deleteDashboard importDashboard "
					+ "orderDashboard removeView removeWidget setAccess",
			"olap.DimensionAccessResource: create delete update",
			"olap.DimensionResource: createSyntheticAttribute deleteSyntheticAttribute updateDimension updateSyntheticAttribute",
			"olap.DynamicElementResource: addFilter create delete deleteFilter update updateFilter",
			"olap.ProjectResource: changeAccess setAccess updateProject",
			"olap.ViewResource: changeAccess create createDynamicElement delete removeUnresolved setAccess update");

	private static final String READS = "reads or checks only";
	private static final String WHOLE = "a whole project or connection: there is the backup, or it is deleted again";

	private static final Map<String, String> NOT_RECORDED = Map.ofEntries(
			Map.entry("etl.BackupResource: restore", "the users' own data from a backup"),
			Map.entry("etl.ChangeResource: redo undo", "undo and redo themselves"),
			Map.entry("etl.CheckResource: adhocLoad adhocProfile load profile", READS),
			Map.entry("etl.ComponentResource: migrate validate", READS),
			Map.entry("etl.DataResource: adhocData data metadata outputs test", READS),
			Map.entry("etl.DatastoreResource: delete drillthrough", "loaded data, not a setting"),
			Map.entry("etl.ExecutionResource: create delete deleteAll run stop stopAll", "runs"),
			Map.entry("etl.FileResource: delete upload", "files on the server"),
			Map.entry("etl.ProjectBackupResource: restore", WHOLE),
			Map.entry("etl.ProjectListResource: create", WHOLE),
			Map.entry("etl.ProjectResource: copy delete restore validate", WHOLE),
			Map.entry("etl.ReconcileResource: reconcile", READS),
			Map.entry("etl.ScheduleResource: create delete update", "shared by the jobs of every project"),
			Map.entry("etl.UserDataResource: addFavourite putFile putUserData removeFavourite", "a user's own data"),
			Map.entry("etl.VariableResource: create delete update", "global variables: of the installation, no project's"),
			Map.entry("olap.ChangeResource: redo undo", "undo and redo themselves"),
			Map.entry("olap.ConnectionResource: cloneConnection createConnection restore", WHOLE),
			Map.entry("olap.DataResource: cells cubeQuery query rank runDashboard runView values", READS),
			Map.entry("olap.DatabaseResource: compact create delete deleteCube deleteDimension load releaseLock rename restore save settings unload unloadAll",
					"OLAP databases, not colibri's settings"),
			Map.entry("olap.DimensionResource: attributeValues queryElements", READS),
			Map.entry("olap.OlapReadsResource: cancel", "running reads"),
			Map.entry("olap.PlanningResource: copy history save undo write", "plan figures: planning has its own undo"),
			Map.entry("olap.ProjectResource: createProject", WHOLE),
			Map.entry("olap.TransferResource: detach drillthrough sharing transfer", "copies of OLAP databases"),
			Map.entry("olap.ViewResource: startLayoutConversion", "a run over all Views, which keeps their former layout itself"));

	@Test
	void everyWriteIsRecordedOrNamed() throws Exception {
		Set<String> known = new TreeSet<>(), found = new TreeSet<>();
		Stream.concat(RECORDED.stream(), NOT_RECORDED.keySet().stream()).forEach(line -> {
			String resource = line.substring(0, line.indexOf(": ") + 2);
			Stream.of(line.substring(resource.length()).split(" ")).forEach(m -> known.add(resource + m));
		});
		for (Class<?> one : List.of(ComponentResource.class, ViewResource.class)) {
			Path folder = Path.of(one.getResource(one.getSimpleName() + ".class").toURI()).getParent();
			try (Stream<Path> files = Files.list(folder)) {
				for (Path f : files.filter(f -> f.toString().endsWith("Resource.class")).toList()) {
					Class<?> resource = Class.forName(one.getPackageName() + "." + f.getFileName().toString().replace(".class", ""), false, one.getClassLoader());
					for (Method m : resource.getDeclaredMethods()) {
						if (!resource.getSimpleName().endsWith("NotFoundResource") && Stream.of(POST.class, PUT.class, PATCH.class, DELETE.class).anyMatch(a -> has(m, a))) {
							found.add(folder.getFileName() + "." + resource.getSimpleName() + ": " + m.getName());
						}
					}
				}
			}
		}
		found.remove("etl.CompanyLookupResource: getCompanies"); // reads only; of the private part, so not there in the public build
		assertEquals(String.join("\n", known), String.join("\n", found));
	}

	private static boolean has(Method m, Class<? extends Annotation> annotation) {
		return m.isAnnotationPresent(annotation);
	}
}
