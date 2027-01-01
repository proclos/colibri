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

package com.proclos.colibriweb.olap;

import java.io.Serializable;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * The OLAP engine's statistics as {@code IConnection.getEngineStatistics()} hands them over (JSON from fluxolap's
 * {@code fluxolap_stats}): {@code engine} is what fluxolap's {@code GET /api/v1/stats} answers, {@code activity} is
 * colibri's own calls into the engine. Unknown fields are ignored, so a newer engine's additions don't break reading.
 * For the OLAP explorer's monitoring.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OlapEngineStatistics(Engine engine, Activity activity) implements Serializable {

	private static final ObjectMapper MAPPER = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

	/** The statistics of a JSON answer, or null for null (a connector without statistics). */
	public static OlapEngineStatistics parse(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			return MAPPER.readValue(json, OlapEngineStatistics.class);
		} catch (Exception e) {
			throw new IllegalArgumentException("Unreadable OLAP engine statistics: " + e.getMessage(), e);
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Engine(String version, long pid, long uptimeSecs, String os, String arch, int cpus, String dataDir, Memory memory, Totals totals,
			List<Database> databases) implements Serializable {
	}

	/** Bytes; a value the platform doesn't report is null. {@code dataBytes}: estimated memory of all stored cells. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Memory(Long rssBytes, Long peakRssBytes, Long limitBytes, Long systemTotalBytes, Long systemAvailableBytes, long dataBytes)
			implements Serializable {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Totals(int databases, int cubes, int dimensions, long elements, long cells) implements Serializable {
	}

	/** One database; the numbers are 0 while it is not loaded. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Database(int id, String name, boolean loaded, int dimensions, long elements, long cells, long bytes, List<Cube> cubes)
			implements Serializable {
	}

	/** One cube; {@code cubeType} is normal, system, attribute or user_info. A cell overwritten since the last compaction is in both tiers. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Cube(int id, String name, @JsonProperty("type") String cubeType, int dimensions, long cells, long hotCells, long coldCells, long hotBytes, long coldBytes,
			int locks) implements Serializable {

		public long bytes() {
			return hotBytes + coldBytes;
		}

		public boolean normal() {
			return "normal".equals(cubeType);
		}
	}

	/** colibri's calls into the engine since its start, per kind. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Activity(Kind read, Kind write, Kind structure) implements Serializable {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Kind(long calls, long cells, long busyMicros, long inFlight) implements Serializable {
	}
}
