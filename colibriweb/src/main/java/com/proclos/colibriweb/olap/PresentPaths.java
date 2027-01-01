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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.proclos.joc.core.PathKey;

/**
 * The distinct combinations of some positions of many cell paths (the row or column dimensions of the non-zero cells of a View:
 * zero suppression, {@code OlapUtil.getPresentGridPaths}). A large View has millions of cells but some hundred thousand rows:
 * a key object and a hash map entry per cell were most of its layout time. Here each position's ids get dense indexes, a
 * combination of indexes is packed into one {@code long} in an open-addressing set, and nothing is allocated per cell. When a
 * position has more distinct ids than its bits hold, the following combinations go into a set of {@link PathKey}s instead.
 */
final class PresentPaths {

	private final int[] positions;
	private final int bits;
	private final IdIndex[] indexes;
	private long[] table = new long[1 << 10];
	private int size;
	private Set<PathKey> overflow;

	PresentPaths(int[] positions) {
		this.positions = positions;
		this.bits = Math.min(31, 63 / Math.max(positions.length, 1));
		this.indexes = new IdIndex[positions.length];
		for (int i = 0; i < positions.length; i++) {
			indexes[i] = new IdIndex();
		}
		Arrays.fill(table, -1L);
	}

	void add(List<Integer> path) {
		long packed = 0;
		for (int i = 0; i < positions.length; i++) {
			int dense = indexes[i].indexOf(PathKey.at(path, positions[i]));
			if (dense >= 1 << bits) {
				addOverflow(path);
				return;
			}
			packed = (packed << bits) | dense;
		}
		insert(packed);
	}

	private void addOverflow(List<Integer> path) {
		if (overflow == null) {
			overflow = new HashSet<>();
		}
		int[] ids = new int[positions.length];
		for (int i = 0; i < ids.length; i++) {
			ids[i] = PathKey.at(path, positions[i]);
		}
		overflow.add(new PathKey(ids));
	}

	private void insert(long packed) {
		int mask = table.length - 1;
		int at = mix(packed) & mask;
		while (table[at] != -1L) {
			if (table[at] == packed) {
				return;
			}
			at = (at + 1) & mask;
		}
		table[at] = packed;
		if (++size * 2 > table.length) {
			grow();
		}
	}

	private void grow() {
		long[] old = table;
		table = new long[old.length * 2];
		Arrays.fill(table, -1L);
		size = 0;
		for (long v : old) {
			if (v != -1L) {
				insert(v);
			}
		}
	}

	private static int mix(long v) {
		v ^= v >>> 33;
		v *= 0xff51afd7ed558ccdL;
		v ^= v >>> 33;
		return (int) v;
	}

	/** The combinations as id lists, the form the layout works with. */
	Set<List<Long>> result() {
		Set<List<Long>> result = new HashSet<>((size + (overflow == null ? 0 : overflow.size())) * 2);
		long mask = (1L << bits) - 1;
		for (long v : table) {
			if (v == -1L) {
				continue;
			}
			Long[] ids = new Long[positions.length];
			for (int i = positions.length - 1; i >= 0; i--) {
				ids[i] = (long) indexes[i].idAt((int) (v & mask));
				v >>>= bits;
			}
			result.add(Arrays.asList(ids));
		}
		if (overflow != null) {
			for (PathKey key : overflow) {
				List<Long> ids = new ArrayList<>(key.size());
				for (int i = 0; i < key.size(); i++) {
					ids.add((long) key.at(i));
				}
				result.add(ids);
			}
		}
		return result;
	}

	/** Element id → dense index (in order of first sight), open addressing. */
	private static final class IdIndex {
		private int[] keys = new int[64];
		private int[] values = new int[64];
		private boolean[] used = new boolean[64];
		private int[] ids = new int[64];
		private int size;

		int indexOf(int id) {
			int mask = keys.length - 1;
			int at = (id * 0x9E3779B9) >>> 7 & mask;
			while (used[at]) {
				if (keys[at] == id) {
					return values[at];
				}
				at = (at + 1) & mask;
			}
			used[at] = true;
			keys[at] = id;
			values[at] = size;
			if (size == ids.length) {
				ids = Arrays.copyOf(ids, size * 2);
			}
			ids[size] = id;
			int index = size++;
			if (size * 2 > keys.length) {
				rehash();
			}
			return index;
		}

		int idAt(int index) {
			return ids[index];
		}

		private void rehash() {
			int[] oldKeys = keys;
			int[] oldValues = values;
			boolean[] oldUsed = used;
			keys = new int[oldKeys.length * 2];
			values = new int[oldKeys.length * 2];
			used = new boolean[oldKeys.length * 2];
			int mask = keys.length - 1;
			for (int i = 0; i < oldKeys.length; i++) {
				if (oldUsed[i]) {
					int at = (oldKeys[i] * 0x9E3779B9) >>> 7 & mask;
					while (used[at]) {
						at = (at + 1) & mask;
					}
					used[at] = true;
					keys[at] = oldKeys[i];
					values[at] = oldValues[i];
				}
			}
		}
	}
}
