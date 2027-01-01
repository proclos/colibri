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

package com.proclos.etl.components.load;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.load.CubeConfigurator.DefaultType;
import com.proclos.etl.core.node.ColumnNode;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class DimensionNode extends ColumnNode {

	public final class LruCache<V> {

		/** The backing map. accessOrder=true gives us LRU ordering. */
		private final Map<String, V> cache;

		// Hit/miss counters, kept alongside the cache so we can empirically judge
		// whether maxSize is actually undersized for a given dimension/load, rather
		// than guessing from element-count vs. maxSize alone -- with normalized
		// source data, consecutive rows often repeat the same coordinates, so the
		// effective hit rate can be good even when maxSize is far below the
		// dimension's total element count.
		private long hits = 0;
		private long misses = 0;

		/**
		 * Creates a new LRU cache with the given maximum size.
		 *
		 * @param maxSize the maximum number of entries that may be stored
		 */
		public LruCache(int maxSize) {
			// initial capacity set to the maximum size, load factor 0.75,
			// and accessOrder=true for LRU behaviour
			this.cache = new LinkedHashMap<String, V>(maxSize, 0.75f, true) {
				@Override
				protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
					// When size() > maxSize we evict the oldest entry
					return size() > maxSize;
				}
			};
		}

		/**
		 * Returns the value for {@code key}. If it is missing, {@code loader} will be invoked to create the value which is then cached.
		 *
		 * @param key    the cache key
		 * @param loader a function that creates the value if absent
		 * @return the cached or newly computed value
		 */
		public synchronized V get(String key, Function<? super String, ? extends V> loader) {
			// computeIfAbsent is available from Java 8 onward
			if (cache.containsKey(key)) {
				hits++;
			} else {
				misses++;
			}
			return cache.computeIfAbsent(key, loader);
		}

		/**
		 * Returns the current number of cached entries.
		 */
		public synchronized int size() {
			return cache.size();
		}

		public synchronized long getHits() {
			return hits;
		}

		public synchronized long getMisses() {
			return misses;
		}

		/** Drops every cached entry (the hit/miss counters stay). */
		public synchronized void invalidate() {
			cache.clear();
		}
	}

	private IDimension dimension;
	private DefaultType defaultType;
	private String defaultValue;
	private Logger log;
	private IConsolidationHandler handler;
	private Integer pos;
	private LruCache<IElement> elementCache = new LruCache<>(1000); // Cache for dimension elements
	/** Per input value that resolved to no element: how many rows named it (the log names each value only once per execution). */
	private final Map<String, Long> unresolved = new HashMap<>();

	protected DimensionNode(String name, Integer pos, IDimension dimension, DefaultType defaultType, String defaultValue, IConsolidationHandler handler,
			Logger log) {
		super(name);
		this.dimension = dimension;
		this.defaultType = defaultType;
		this.defaultValue = defaultValue;
		this.handler = handler;
		this.log = log;
		this.pos = pos;
	}

	/**
	 * According to default mode handle the missing element. If default mode is "defaultBase", the dimension element is replaced by the "default" element. If the mode is
	 * "defaultConsolidate" then the missing dimension element is created and consolidated under default element
	 * 
	 * @param dimensionName  the name of the dimension
	 * @param missingElement the name of the element that is missed in that dimension
	 * @return the element that will be replace the missing element
	 */
	private IElement handleMissing(String dimensionName, String missingElement, String columnName) {
		if (defaultValue == null) {
			log.warn("Default Element not set.");
			return null;
		}
		String resolvedValue = defaultValue.replace("?", columnName);
		IElement defaultElem = dimension.getElementByName(resolvedValue);

		if (defaultElem == null) {
			log.warn("Coordinate " + missingElement + " and default element " + resolvedValue + " not found in dimension " + dimensionName
					+ ". Ensure that the default element exists in this dimension.");
			return null;
		}
		if (defaultType.equals(DefaultType.MAPTODEFAULT)) {
			log.info("In Dimension " + dimensionName + ", element " + missingElement + " does not exist. It will be replaced with element " + defaultValue
					+ ".");
			return defaultElem;
		} else {
			if (missingElement.isEmpty()) {
				log.warn("Empty coordinate in dimension " + dimensionName);
				return null;
			}

			IElement newlyBuiltElement = dimension.addBaseElement(missingElement, ElementType.ELEMENT_NUMERIC);
			handler.addElement(dimension, defaultElem, newlyBuiltElement);
			log.info("Element " + missingElement + " is added to dimension " + dimensionName + ".");
			return newlyBuiltElement;
		}
	}

	/**
	 * Gets the value If there is a Column serving as input for this proxy node, then the get Operation is delegated and the value delivered from the input column is returned. Else the
	 * internal value is returned.
	 */
	public IElement getValue() {
		String elementName = getInput().getValueAsString();
		IElement element = elementCache.get(elementName, name -> dimension.getElementByName(name));
		if (element == null) {
			// if no handling for missing elements is required, simply warn the user
			String message = elementName.isEmpty() ? "Empty coordinate in dimension " + dimension.getName()
					: "Coordinate " + elementName + " not found in dimension " + dimension.getName();
			if (defaultType.equals(DefaultType.WARNING)) {
				log.warn(message);
			}
			if (defaultType.equals(DefaultType.ERROR)) {
				log.error(message);
			}
			if (defaultType.equals(DefaultType.INFO)) {
				log.info(message);
			} else {
				// handle the missing element otherwise
				element = handleMissing(dimension.getName().toLowerCase(), elementName, dimension.getName());
			}
		}
		return element;
	}

	/**
	 * The element for a name whose element another job deleted while this load ran: what a new row naming it would get. Default type createUnderDefault
	 * creates the element again below the default element, mapToDefault gives the default element; for the other types there is none ({@code null}).
	 */
	IElement replaceDeleted(String elementName) {
		if (defaultType != DefaultType.CREATEUNDERDEFAULT && defaultType != DefaultType.MAPTODEFAULT) {
			return null;
		}
		IElement element = dimension.getElementByName(elementName); // a row or cell before may have created it already
		return element != null ? element : handleMissing(dimension.getName().toLowerCase(), elementName, dimension.getName());
	}

	/**
	 * Counts the current row for its input value, which resolved to no element. The cube load calls this once per row; {@link #getValue()}
	 * can't count, since writing the row to a drillthrough table resolves the same value again.
	 */
	void countUnresolved() {
		synchronized (unresolved) {
			unresolved.merge(getInput().getValueAsString(), 1L, Long::sum);
		}
	}

	/**
	 * The input values that resolved to no element of this dimension so far, with the number of rows that named each:
	 * those rows were not written. An empty value is the key "".
	 */
	public Map<String, Long> getUnresolved() {
		synchronized (unresolved) {
			return new HashMap<>(unresolved);
		}
	}

	public IDimension getDimension() {
		return dimension;
	}

	/**
	 * Exposes the element cache's hit/miss counters for diagnostic logging (see {@link CubeLoad#exportData}). Returns {@code null} once {@link #clear()} has
	 * released the cache.
	 */
	public LruCache<IElement> getElementCache() {
		return elementCache;
	}

	/**
	 * Forgets the elements looked up so far, so the next rows look them up in the dimension again: after the dimension was reloaded because another job
	 * deleted elements of it while this load ran (see {@link CubeLoad}'s handling of a stale element).
	 */
	public void invalidateElementCache() {
		LruCache<IElement> cache = elementCache;
		if (cache != null) {
			cache.invalidate();
		}
	}

	public Integer getPos() {
		return pos;
	}

	public void clear() {
		if (elementCache != null) {
			elementCache = null;
		}
	}

}
