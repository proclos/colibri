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
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.execution.ResultCodes.DataTargets;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

/** Executions as JSON, and waiting for one to end. */
final class Executions {

    /** Seconds to wait when the caller gives no timeout, and at most. */
    static final int DEFAULT_TIMEOUT = 60;
    static final int MAX_TIMEOUT = 3600;

    private Executions() {
    }

    /**
     * Whether the execution has ended: a stop date and a final status. The stop date is set a moment before the status
     * leaves "Running", so both are checked.
     */
    static boolean finished(ExecutionState state) {
        if (state == null || state.getStopDate() == null) {
            return false;
        }
        Codes status = state.getStatus();
        return status != Codes.statusRunning && status != Codes.statusQueued && status != Codes.statusStopping && status != Codes.statusInterrupting;
    }

    /**
     * The state once the execution has ended, or the current one after the timeout. Polls the executor rather than
     * waiting on the execution's future, which does not exist yet while the execution is queued (the old
     * {@code waitForTermination} returned "Queued" at once).
     */
    static ExecutionState waitFor(Long id, Integer timeoutSeconds) throws Exception {
        int timeout = timeoutSeconds == null ? DEFAULT_TIMEOUT : Math.max(0, Math.min(timeoutSeconds, MAX_TIMEOUT));
        long until = System.currentTimeMillis() + timeout * 1000L;
        ExecutionState state = Executor.getInstance().getExecutionState(id, false);
        long pause = 100;
        while (!finished(state) && System.currentTimeMillis() < until) {
            Thread.sleep(pause);
            pause = Math.min(pause * 2, 1000);
            state = Executor.getInstance().getExecutionState(id, false);
        }
        return state;
    }

    static Properties properties(Map<String, String> variables) {
        Properties properties = new Properties();
        if (variables != null) {
            variables.forEach((k, v) -> {
                if (k != null && v != null) {
                    properties.setProperty(k, v);
                }
            });
        }
        return properties;
    }

    static EtlPayloads.Execution dto(ExecutionState state) {
        EtlPayloads.Execution dto = new EtlPayloads.Execution();
        dto.id = state.getId();
        dto.project = state.getProject();
        dto.scope = state.getType();
        dto.name = state.getName();
        dto.executionType = state.getExecutionType() != null ? state.getExecutionType().toString() : null;
        dto.status = ResultCodes.getString(state.getStatus());
        dto.statusCode = Integer.parseInt(ResultCodes.getNumeric(state.getStatus()));
        dto.finished = finished(state);
        dto.errors = state.getErrors();
        dto.warnings = state.getWarnings();
        dto.started = state.getStartDate();
        dto.stopped = state.getStopDate();
        dto.user = state.getUserName();
        dto.firstError = state.getFirstErrorMessage();
        DataTargets target = state.getDataTarget();
        if (target == DataTargets.CSV_INLINE || target == DataTargets.XML_INLINE || target == DataTargets.CSV_PERSISTENCE) {
            dto.data = state.getData();
        }
        dto.columns = columns(state.getMetadata());
        return dto;
    }

    static List<EtlPayloads.Column> columns(Row row) {
        if (row == null) {
            return null;
        }
        List<EtlPayloads.Column> result = new ArrayList<>();
        for (IColumn column : row.getColumns()) {
            EtlPayloads.Column c = new EtlPayloads.Column();
            c.name = column.getName();
            c.position = row.indexOf(column) + 1;
            c.type = column.getValueType().getCanonicalName();
            c.originalName = column.getAliasElement() != null ? column.getAliasElement().getOrigin() : column.getName();
            result.add(c);
        }
        return result;
    }
}
