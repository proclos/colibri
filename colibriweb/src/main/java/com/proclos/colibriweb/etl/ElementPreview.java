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

package com.proclos.colibriweb.etl;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.execution.ResultCodes.DataTargets;
import com.proclos.etl.core.util.Errors;

/**
 * Reads the elements a tree source delivers, as one row per element with its attributes (view {@code ea}), and waits
 * for them: for the DimensionLoad's meanings panel (plan ai-mcp-integration §7.6), where the designer writes a meaning
 * beside each element. Runs the source as a data execution like the ETL API's data read, with the project's variables.
 */
public final class ElementPreview {

	private static final Logger log = LogManager.getLogger(ElementPreview.class);

	/** The header (":element" first, then the attributes), the rows, whether more elements came than were read. */
	public record Result(List<String> header, List<List<String>> rows, boolean truncated) {
	}

	private ElementPreview() {
	}

	/** At most {@code max} elements of the source at {@code locator}; an exception says why the read failed. */
	public static Result read(Locator locator, int max, int timeoutSeconds, String user) throws Exception {
		Execution execution = Executor.getInstance().createData(locator, new Properties(), "ea", null, user);
		execution.setInitializeCallback(executable -> executable.getParameter().setProperty("sample", String.valueOf(max + 1)));
		execution.getExecutionState().setDataTarget(DataTargets.CSV_INLINE);
		Executor.getInstance().addExecution(execution);
		Executor.getInstance().runExecution(execution.getKey());
		try {
			long until = System.currentTimeMillis() + timeoutSeconds * 1000L;
			ExecutionState state = Executor.getInstance().getExecutionState(execution.getKey(), false);
			long pause = 100;
			while (!finished(state) && System.currentTimeMillis() < until) {
				Thread.sleep(pause);
				pause = Math.min(pause * 2, 1000);
				state = Executor.getInstance().getExecutionState(execution.getKey(), false);
			}
			if (!finished(state)) {
				Executor.getInstance().stop(execution.getKey());
				throw new IllegalStateException("the source did not finish within " + timeoutSeconds + " s");
			}
			if (state.getStatus() != Codes.statusOK && state.getStatus() != Codes.statusWarnings) {
				String first = state.getFirstErrorMessage();
				throw new IllegalStateException("the source ended with " + state.getStatus() + (first != null ? ": " + first : ""));
			}
			List<List<String>> rows = csv(state.getData() == null ? "" : state.getData());
			List<String> header = rows.isEmpty() ? List.of() : rows.get(0);
			List<List<String>> values = rows.isEmpty() ? List.of() : new ArrayList<>(rows.subList(1, rows.size()));
			boolean truncated = values.size() > max;
			return new Result(header, truncated ? values.subList(0, max) : values, truncated);
		} finally {
			try {
				if (execution.getExecutionState() instanceof ExecutionInfo info) {
					info.doCleanUp();
				}
			} catch (Exception e) {
				log.warn("Element preview " + execution.getKey() + ": clean-up failed: " + Errors.describe(e));
			}
		}
	}

	private static boolean finished(ExecutionState state) {
		if (state == null || state.getStopDate() == null) {
			return false;
		}
		Codes status = state.getStatus();
		return status != Codes.statusRunning && status != Codes.statusQueued && status != Codes.statusStopping && status != Codes.statusInterrupting;
	}

	/** The rows of CSV text as the data execution writes it (";"-separated, '"' quoting, '""' for a quote). */
	static List<List<String>> csv(String text) {
		List<List<String>> rows = new ArrayList<>();
		List<String> row = new ArrayList<>();
		StringBuilder field = new StringBuilder();
		boolean quoted = false;
		boolean any = false;
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			if (quoted) {
				if (ch == '"') {
					if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
						field.append('"');
						i++;
					} else {
						quoted = false;
					}
				} else {
					field.append(ch);
				}
			} else if (ch == '"') {
				quoted = true;
				any = true;
			} else if (ch == ';') {
				row.add(field.toString());
				field.setLength(0);
				any = true;
			} else if (ch == '\n' || ch == '\r') {
				if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
					i++;
				}
				if (any || field.length() > 0) {
					row.add(field.toString());
					rows.add(row);
				}
				row = new ArrayList<>();
				field.setLength(0);
				any = false;
			} else {
				field.append(ch);
				any = true;
			}
		}
		if (any || field.length() > 0) {
			row.add(field.toString());
			rows.add(row);
		}
		return rows;
	}
}
