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

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.joc.IDimension;

public class DynamicElementCache {

	private Instant creationDate = Instant.now();
	private ConcurrentMap<String, DynamicsData> lookup = new ConcurrentHashMap<>();

	public class DynamicsData {
		public Map<IDynamicAccess, CompletableFuture<ITreeManager>> dynamics;
		private AtomicLong idGenerator;
		private final long stamp = DynamicElementChanges.now(); // taken before reading the elements

		public DynamicsData(ManagedDimension managedDimension, IDimension tree) {
			this.idGenerator = new AtomicLong(Integer.MIN_VALUE / 2); // reserved range for globals
			DynamicElementCalculator calculator = new DynamicElementCalculator();
			dynamics = calculator.calculateDynamicElements(managedDimension.getGlobalDynamicElements().stream().filter(e -> e.getActive()).toList(), tree,
					idGenerator);
		}

		public Map<IDynamicAccess, CompletableFuture<ITreeManager>> getDynamics() {
			return new HashMap<>(dynamics);
		}

		public boolean isFinished() {
			return dynamics.values().stream().allMatch(CompletableFuture::isDone);
		}

		public AtomicLong getIdGenerator() {
			return idGenerator;
		}
	}

	public DynamicsData get(String key, ManagedDimension dimension, IDimension tree) throws ComponentRuntimeException {
		// recalculate when the dimension's dynamic elements changed anywhere since this entry was built
		lookup.computeIfPresent(key, (k, data) -> DynamicElementChanges.changedSince(k, data.stamp) ? null : data);
		return lookup.computeIfAbsent(key, s -> new DynamicsData(dimension, tree));
	}

	public Instant getCreationDate() {
		return creationDate;
	}

	public synchronized void checkValid(Instant modificationDate) {
		if (getCreationDate().isBefore(modificationDate)) {
			lookup.clear();
			creationDate = Instant.now();
		}
	}

	public void remove(String key) {
		lookup.remove(key);
	}

	public void clear() {
		lookup.clear();
	}
}
