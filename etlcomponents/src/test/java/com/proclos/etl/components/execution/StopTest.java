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
package com.proclos.etl.components.execution;

import static com.proclos.etl.components.TestProject.h2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.proclos.etl.components.TestProject;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.util.NamingUtil;

/** Runs that are stopped: while they run, while they wait for a thread, all at once, and by the end of the server. */
@Timeout(120)
public class StopTest {

	/** The scripts of the jobs note here that they have begun. */
	public static final Map<String, Boolean> BEGUN = new ConcurrentHashMap<>();

	private static final String LISTENS = "while (API.isExecutable()) Thread.sleep(20)";
	private static final String DEAF = "Thread.sleep(100000)";

	private static void project(String name, String script) throws Exception {
		new TestProject(name, h2("db", name), "<variable name=\"run\"><default>0</default></variable>",
				"<load name=\"Create\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>create table if not exists done(n int)</query></load>",
				"<job name=\"J\" type=\"Groovy\"><jobscript><![CDATA[" + StopTest.class.getName() + ".BEGUN.put('" + name + "' + API.getProperty('run'), true)\n" + script
						+ "\nAPI.executeLoad('Create')]]></jobscript></job>");
	}

	private static Execution start(String project, int run, String syncMode) throws Exception {
		Properties variables = new Properties();
		variables.setProperty("run", String.valueOf(run));
		variables.setProperty(NamingUtil.internal("syncMode"), syncMode);
		Execution execution = Executor.getInstance().createExecution(Locator.parse(project + ".jobs.J"), variables, null, "test");
		Executor.getInstance().addExecution(execution);
		Executor.getInstance().runExecution(execution.getKey());
		return execution;
	}

	private static void awaitBegun(String key) throws InterruptedException {
		while (!BEGUN.containsKey(key)) {
			Thread.sleep(10);
		}
	}

	private static Codes statusOf(Execution execution) throws InterruptedException {
		for (int i = 0; i < 500 && execution.isActive(); i++) {
			Thread.sleep(20);
		}
		return execution.getExecutionState().getStatus();
	}

	@Test
	void aJobThatListensEndsAsStopped() throws Exception {
		project("stop-listens", LISTENS);
		Execution run = start("stop-listens", 1, "PARALLEL");
		awaitBegun("stop-listens1");
		assertEquals(Codes.statusStopped, Executor.getInstance().stop(run.getKey(), 20).get().getStatus());
		assertTrue(run.isFinished());
		assertTrue(Executor.getInstance().getUnfinishedExecutions().stream().noneMatch(s -> s.getId().equals(run.getKey())));
	}

	@Test
	void aJobThatDoesNotIsInterrupted() throws Exception {
		project("stop-deaf", DEAF);
		Execution run = start("stop-deaf", 1, "PARALLEL");
		awaitBegun("stop-deaf1");
		long start = System.nanoTime();
		Executor.getInstance().forceStop(run.getKey(), 1);
		assertEquals(Codes.statusInterrupted, statusOf(run));
		long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
		assertTrue(seconds >= 1 && seconds < 10, seconds + " s");
	}

	@Test
	void aRunThatWaitsNeverBegins() throws Exception {
		project("stop-queued", LISTENS);
		Execution first = start("stop-queued", 1, "SINGLE");
		awaitBegun("stop-queued1");
		Execution second = start("stop-queued", 2, "SINGLE");
		assertEquals(Codes.statusQueued, second.getExecutionState().getStatus());
		Executor.getInstance().stop(second.getKey()).get();
		assertEquals(Codes.statusAborted, statusOf(second));
		Executor.getInstance().stop(first.getKey()).get();
		assertEquals(Codes.statusStopped, statusOf(first));
		Execution third = start("stop-queued", 3, "SINGLE"); // the queue goes on
		awaitBegun("stop-queued3");
		Executor.getInstance().stop(third.getKey()).get();
		assertEquals(Codes.statusStopped, statusOf(third));
		assertTrue(!BEGUN.containsKey("stop-queued2"));
	}

	/** Before, the end of the running one made room for the next. */
	@Test
	void stoppingAllMeansAlsoThoseThatWait() throws Exception {
		project("stop-all", LISTENS);
		Execution first = start("stop-all", 1, "SINGLE");
		awaitBegun("stop-all1");
		Execution second = start("stop-all", 2, "SINGLE");
		Executor.getInstance().stopAll();
		assertEquals(Codes.statusStopped, statusOf(first));
		assertEquals(Codes.statusAborted, statusOf(second));
		assertTrue(!BEGUN.containsKey("stop-all2"));
	}

	@Test
	void aRestartedExecutorLeavesNoRunOpen() throws Exception {
		project("stop-reboot", DEAF);
		Execution first = start("stop-reboot", 1, "SINGLE");
		awaitBegun("stop-reboot1");
		Execution second = start("stop-reboot", 2, "SINGLE");
		Executor.getInstance().reboot();
		assertEquals(Codes.statusInterrupted, statusOf(first)); // before: completed successfully
		assertEquals("Ended by a restart of the ETL executor.", first.getExecutionState().getFirstErrorMessage());
		assertEquals(Codes.statusAborted, statusOf(second));
		project("stop-rebooted", LISTENS);
		Execution next = start("stop-rebooted", 1, "SINGLE");
		awaitBegun("stop-rebooted1");
		Executor.getInstance().stop(next.getKey()).get();
		assertEquals(Codes.statusStopped, statusOf(next));
	}

	/** In a process of its own, as the thread pools end with the executor. */
	@Test
	void theEndOfTheServer(@TempDir Path directory) throws Exception {
		String classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
		File output = directory.resolve("output.txt").toFile();
		Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", classes, StopTest.class.getName()).directory(directory.toFile())
				.redirectErrorStream(true).redirectOutput(output).start();
		boolean ended = process.waitFor(90, TimeUnit.SECONDS);
		process.destroyForcibly();
		String text = Files.readString(output.toPath());
		assertTrue(ended, text);
		assertEquals(List.of("listening statusInterrupted Failed because of server shutdown.", "deaf statusInterrupted Failed because of server shutdown.", "waiting statusAborted null", "refused"),
				text.lines().filter(l -> l.startsWith("> ")).map(l -> l.substring(2)).toList(), text);
	}

	public static void main(String[] args) throws Exception {
		project("end-listens", LISTENS);
		project("end-deaf", DEAF);
		Execution listening = start("end-listens", 1, "PARALLEL");
		Execution deaf = start("end-deaf", 1, "SINGLE");
		awaitBegun("end-listens1");
		awaitBegun("end-deaf1");
		Execution waiting = start("end-deaf", 2, "SINGLE");
		Executor.getInstance().shutdown();
		statusOf(listening);
		statusOf(deaf);
		print("listening", listening);
		print("deaf", deaf);
		print("waiting", waiting);
		try {
			start("end-listens", 2, "PARALLEL");
			System.out.println("> begun");
		} catch (ExecutionException e) {
			System.out.println("> refused");
		}
		System.exit(0);
	}

	private static void print(String name, Execution execution) throws Exception {
		ExecutionState state = execution.getExecutionState();
		ExecutionState stored = StateManager.getInstance().getResult(execution.getKey());
		System.out.println("> " + name + " " + (stored != null ? stored : state).getStatus() + " " + state.getFirstErrorMessage());
	}

	@Test
	void whatIsNotThereCannotBeStopped() {
		assertThrows(ExecutionException.class, () -> Executor.getInstance().stop(-5L));
		assertThrows(ExecutionException.class, () -> Executor.getInstance().removeExecution(-5L, false));
	}
}
