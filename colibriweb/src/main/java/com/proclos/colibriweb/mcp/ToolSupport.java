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

import java.util.List;
import java.util.concurrent.Callable;

import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.rest.ApiException;
import com.proclos.joc.OlapReadCancelledException;

import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.ws.rs.core.Response.Status;

/** Helpers of every MCP server's tools: API calls with their errors as the tool's error, and text. */
final class ToolSupport {

	private ToolSupport() {
	}

	/** A value in quotes for an answer, "(none)" for no value. */
	static String quoted(String s) {
		return s == null || s.isBlank() ? "(none)" : "\"" + s + "\"";
	}

	static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	static String oneLine(String s, int max) {
		String t = s.trim().replaceAll("\\s+", " ");
		return t.length() > max ? t.substring(0, max - 1) + "…" : t;
	}

	/** Runs an ETL API call; its error (status, message, problems) becomes the tool's error text. */
	static <T> T call(Callable<T> action) {
		try {
			return action.call();
		} catch (ToolCallException e) {
			throw e;
		} catch (ApiException e) {
			List<String> problems = e.getProblems();
			String text = problems != null && problems.size() > 1 ? e.getMessage() + "\n- " + String.join("\n- ", problems.subList(1, problems.size()))
					: e.getMessage();
			throw new ToolCallException(text);
		} catch (OlapReadCancelledException e) {
			throw new ToolCallException(ApiReads.message(e));
		} catch (RuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new ToolCallException(e.getMessage() != null ? e.getMessage() : e.toString());
		}
	}

	/** As {@link #call}, for a lookup: what is not found is answered with where to look, {@code hint}, a sentence for the model. */
	static <T> T find(Callable<T> lookup, String hint) {
		return call(() -> {
			try {
				return lookup.call();
			} catch (ApiException e) {
				if (e.getStatus() != Status.NOT_FOUND) {
					throw e;
				}
				throw new ToolCallException(e.getMessage() + (e.getMessage().endsWith("?") ? " " : ". ") + hint);
			}
		});
	}
}
