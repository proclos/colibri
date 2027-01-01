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

import com.proclos.colibriweb.ISelector;
import com.proclos.colibriweb.ITreeFilterable;

public abstract class AbstractTreeFilterable<T extends ISelector> implements ITreeFilterable {

    private boolean visible = true;
    private T component;
    private boolean dependency = true;

    public AbstractTreeFilterable(T component, boolean dependency) {
        this.component = component;
        this.dependency = dependency;
    }

    @Override
    public boolean isVisible() {
        return visible;
    }

    @Override
    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    public String toString() {
        return component.getName();
    }

    public T getComponent() {
        return component;
    }

    public abstract String getType();

    public boolean isDependency() {
        return dependency;
    }

    public void setDependency(boolean dependency) {
        this.dependency = dependency;
    }

    public String getDirectionFilter() {
        return isDependency() ? "" : "color:var(--scope-color-dark);";
    }

}
