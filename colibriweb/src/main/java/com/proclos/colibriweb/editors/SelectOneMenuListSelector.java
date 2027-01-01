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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.proclos.colibriweb.entity.ICopyable;

public class SelectOneMenuListSelector<T> implements ICopyable<SelectOneMenuListSelector<T>> {

    private class SelectionList extends ArrayList<T> {
        private static final long serialVersionUID = -3193490447496102240L;

        @Override
        public boolean add(T item) {
            boolean result = super.add(item);
            selectionApplied(item);
            return result;
        }

    }

    private List<T> selectionList = null;
    private List<T> selectionRoot = null;

    private List<T> selectionFilter = null;
    private Runnable selectCallback = null;

    public SelectOneMenuListSelector() {

    }

    public SelectOneMenuListSelector(T selection, List<T> selectionRoot) {
        if (selection != null) {
            getSelectionList().add(selection);
        }
        this.selectionRoot = selectionRoot;
    }

    public SelectOneMenuListSelector(List<T> selectionList, List<T> selectionRoot) {
        this.selectionRoot = selectionRoot;
        getSelectionList().addAll(selectionList);
    }

    public T getSelection() {
        if (getSelectionList().size() > 0) {
            return getSelectionList().get(0);
        }
        return null;
    }

    // handler for callback and subclasses
    protected void selectionApplied(T selection) {
        if (selectCallback != null) {
            selectCallback.run();
        }
    }

    protected void setSelectionInternal(T selection) {
        if (selection == null) {
            getSelectionList().clear();
        } else {
            if (getSelectionList().contains(selection)) {
                getSelectionList().remove(selection);
            }
            getSelectionList().add(0, selection);
        }
    }

    public void setSelection(T selection) {
        // we have to check for change first, since this is also triggered by form submit
        if (!Objects.equals(selection, getSelection())) {
            setSelectionInternal(selection);
            selectionApplied(selection);
        }
    }

    public List<T> getSelectionRoot() {
        return selectionRoot;
    }

    public void setSelectionRoot(List<T> selectionRoot) {
        this.selectionRoot = selectionRoot;
    }

    public List<T> getSelectionList() {
        if (selectionList == null) {
            selectionList = new SelectionList();
        }
        return selectionList;
    }

    @Override
    public SelectOneMenuListSelector<T> copyOf() {
        return copyOf(new SelectOneMenuListSelector<T>());
    }

    @Override
    public <S extends SelectOneMenuListSelector<T>> S copyOf(S copy) {
        copy.setSelection(getSelection());
        copy.getSelectionList().addAll(getSelectionList());
        copy.setSelectionRoot(getSelectionRoot());
        copy.setSelectCallback(getSelectCallback());
        return copy;
    }

    public List<T> getSelectionFilter() {
        if (selectionFilter == null) {
            selectionFilter = new ArrayList<T>();
            selectionFilter.addAll(getSelectionRoot());
        }
        return selectionFilter;
    }

    public void setSelectionFilter(List<T> selectionFilter) {
        this.selectionFilter = selectionFilter;
    }

    public void resetFilter() {
        if (selectionRoot == null) { // no selection set. empty dropdown...
            selectionRoot = new ArrayList<>();
        }
        setSelectionFilter(new ArrayList<>(getSelectionRoot()));
    }

    public Runnable getSelectCallback() {
        return selectCallback;
    }

    public void setSelectCallback(Runnable selectCallback) {
        this.selectCallback = selectCallback;
    }

}
