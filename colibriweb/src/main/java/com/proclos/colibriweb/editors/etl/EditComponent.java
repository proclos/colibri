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

package com.proclos.colibriweb.editors.etl;

import java.util.Collections;
import java.util.List;

public class EditComponent<T> implements IEditComponent<T> {
	protected Class<T> itemClass;
	protected List<T> items;
	private Integer maxItems;
	private Integer minItems;
	private boolean mayMove = false;
	protected T newItem = null;

	public EditComponent(List<T> items, Class<T> itemClass, Integer minItems, Integer maxItems) {
		super();
		this.items = items;
		this.itemClass = itemClass;
		this.maxItems = maxItems;
		this.minItems = minItems;
	}

	protected void listChanged() {
	}

	public void createUI() {
		// avoid interpreting as JSF navigation case
		create();
	}

	public T create() {
		T item = createNewItem();
		items.add(item);
		listChanged();
		return item;
	}

	public T createAfter(T afterItem) {
		if (items.contains(afterItem)) {
			T item = createNewItem();
			items.add(items.indexOf(afterItem) + 1, item);
			listChanged();
			return item;
		}
		return null;
	}

	public T createBefore(T beforeItem) {
		if (items.contains(beforeItem)) {
			T item = createNewItem();
			items.add(items.indexOf(beforeItem), item);
			listChanged();
			return item;
		}
		return null;
	}

	public void delete(int index) {
		items.remove(index);
		listChanged();
	}

	public void delete(T item) {
		delete(index(item));
	}

	public void deleteAll() {
		for (int i = (items.size() - 1); i >= 0; i--) {
			delete(i);
		}
	}

	public List<T> getItems() {
		return items;
	}

	protected T createNewItem() {
		T item = null;
		try {
			item = (T) itemClass.getDeclaredConstructor().newInstance();
			return item;
		} catch (Exception e) {
			return null;
		} finally {
			newItem = item;
		}
	}

	@Override
	public boolean canCreateNewItem() {
		return (maxItems == null || maxItems > items.size());
	}

	public boolean canDeleteItem() {
		return minItems < items.size();
	}

	public Integer getMaxItems() {
		return maxItems;
	}

	public void setMaxItems(Integer maxItems) {
		this.maxItems = maxItems;
	}

	public Integer getMinItems() {
		return minItems;
	}

	public void setMinItems(Integer minItems) {
		this.minItems = minItems;
	}

	public int index(T item) {
		return items.indexOf(item);
	}

	public void moveUp(T item) {
		int index = items.indexOf(item);
		Collections.swap(items, index, index - 1);
		listChanged();
	}

	public void moveDown(T item) {
		int index = items.indexOf(item);
		Collections.swap(items, index, index + 1);
		listChanged();
	}

	protected boolean isMayMove() {
		return mayMove;
	}

	protected void setMayMove(boolean mayMove) {
		this.mayMove = mayMove;
	}

}
