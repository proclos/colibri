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

package com.proclos.colibriweb.editors;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;


public class TreeFilter<T extends ITreeFilterable> implements Serializable {

	/**
	 * 
	 */
	private static final long serialVersionUID = -4500373748291105014L;

	private String filter;

	private TreeNode<T> content;
	private Set<TreeNode<T>> filteredItems = new LinkedHashSet<TreeNode<T>>();
	private List<TreeNode<T>> rootNodes = new ArrayList<TreeNode<T>>();
	private int maxChildNodes = Integer.MAX_VALUE;
	private int minFilterDigits = 1;
	private Function<Object, Boolean> filterFunction;
	private Runnable filterChangeListener;

	public Runnable getFilterChangeListener() {
		return filterChangeListener;
	}

	public void setFilterChangeListener(Runnable filterChangeListener) {
		this.filterChangeListener = filterChangeListener;
	}

	public Function<Object, Boolean> getFilterFunction() {
		return filterFunction;
	}

	public void setFilterFunction(Function<Object, Boolean> filterFunction) {
		this.filterFunction = filterFunction;
	}

	public List<TreeNode<T>> autocomplete(Object suggest) {
		String filter = (String) suggest;
		if (StringUtils.isEmpty(filter) || filter.length() < 2) {
			return new ArrayList<TreeNode<T>>(0);
		}
		List<TreeNode<T>> itemList = new ArrayList<TreeNode<T>>();
		for (TreeNode<T> metadata : content.getChildren()) {
			addItemsToList(metadata, itemList);
		}
		return itemList;
	}

	private void buildFilterTree(List<TreeNode<T>> nodes, TreeNode<T> parent, int maxNodes) {
		List<TreeNode<T>> childNodes = new ArrayList<>();
		for (int i = 0; i < nodes.size(); i++) {
			TreeNode<T> node = nodes.get(i);

			// --- logic for Ts ------------------------------
			T data = node.getData();
			if (!data.isGroup()) {
				if (data.isVisible()) {
					TreeNode<T> filterNode = new DefaultTreeNode<>(data.getType(), data, null);
					childNodes.add(filterNode);
					if (node.isSelected()) {
						filteredItems.add(filterNode);
					}
					filterNode.setSelected(node.isSelected());
					if (node.getChildren().size() > 0) {
						buildFilterTree(node.getChildren(), filterNode, maxNodes);
					}
					filterNode.setExpanded(filterNode.getChildren().size() > 0);
				}
			} else {
				// --- group node -------------------------------------------
				TreeNode<T> filterNode = new DefaultTreeNode<>(data.getType(), data, null);
				buildFilterTree(node.getChildren(), filterNode, maxNodes);
				if (filterNode.getChildren().size() > 0) {
					childNodes.add(filterNode);
					filterNode.setSelected(node.isSelected());
					filterNode.setExpanded(filterNode.getChildren().size() > 0);
				}
			}

			if (childNodes.size() >= maxNodes) {
				break;
			}
		}
		parent.getChildren().addAll(childNodes);
	}

	public synchronized Set<TreeNode<T>> filter() {
		if (!hasFilter() || filter.length() >= getMinFilterDigits()) {
			// reset filter
			content.getChildren().clear();
			content.getChildren().addAll(rootNodes);
			if (hasFilter()) {
				filteredItems.clear();
				matchFilter(content);
				content.getChildren().clear();
				buildFilterTree(rootNodes, content, getMaxChildNodes());
			} else {
				filteredItems.clear();
			}
		}
		if (filterChangeListener != null) {
			filterChangeListener.run();
		}
		return filteredItems;
	}

	public TreeNode<T> getContent() {
		return content;
	}

	public Set<TreeNode<T>> getFilteredNodes() {
		return filteredItems;
	}

	public List<TreeNode<T>> getRootNodes() {
		return rootNodes;
	}

	public String getFilter() {
		return filter;
	}

	public boolean isFiltered(TreeNode<T> item) {
		if (item == null) {
			return false;
		}
		if (!hasFilter()) {
			return true;
		}
		return filteredItems.contains(item);
	}

	public void resetFilter() {
		setFilter(null);
		filter();
	}

	public void setContent(TreeNode<T> content) {
		this.content = content;
		rootNodes.clear();
		rootNodes.addAll(content.getChildren());
	}

	public void setFilter(String filter) {
		this.filter = filter;
	}

	public boolean hasFilter() {
		return !StringUtils.isAllBlank(filter);
	}

	private void addItemsToList(TreeNode<T> metadata, List<TreeNode<T>> itemList) {
		if (matches(metadata)) {
			itemList.add(metadata);
		}
		if (metadata.getChildren() != null && !metadata.getChildren().isEmpty()) {
			for (TreeNode<T> child : metadata.getChildren()) {
				addItemsToList(child, itemList);
			}
		}
	}

	private boolean matches(TreeNode<T> item) {
		if (filterFunction != null) {
			return item.getData().matches(filterFunction);
		} else {
			return !hasFilter() ? false : item.getData().matches(filter.toLowerCase());
		}
	}

	private void matchFilter(TreeNode<T> item) {
		if (matches(item)) {
			item.setSelected(true);
			T data = item.getData();
			data.setVisible(true);
			TreeNode<T> parent = item.getParent();
			while (parent != null) {
				parent.setExpanded(true);
				if (parent.getData() instanceof T) {
					data = parent.getData();
					data.setVisible(true);
				}
				parent = parent.getParent();
			}
		} else {
			item.setExpanded(false);
			item.setSelected(false);
			T data = item.getData();
			data.setVisible(!hasFilter());
		}
		for (TreeNode<T> child : item.getChildren()) {
			matchFilter(child);
		}
	}

	public int getMaxChildNodes() {
		return maxChildNodes;
	}

	public void setMaxChildNodes(int maxChildNodes) {
		this.maxChildNodes = maxChildNodes;
	}

	public int getMinFilterDigits() {
		return minFilterDigits;
	}

	public void setMinFilterDigits(int minFilterDigits) {
		this.minFilterDigits = minFilterDigits;
	}

	private void closeNode(TreeNode<T> node) {
		node.setExpanded(false);
	}

}
