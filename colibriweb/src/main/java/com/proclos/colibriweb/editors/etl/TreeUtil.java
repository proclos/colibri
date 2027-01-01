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

import org.omnifaces.model.tree.TreeModel;

public class TreeUtil {
    public static <T> TreeModel<T> findTreeNode(TreeModel<T> searchRoot, String rowKey) {
        String SEPARATOR = "_";
        if (rowKey == null || searchRoot == null) {
            return null;
        }

        if (rowKey.equals("root")) {
            return searchRoot;
        }

        String[] paths = rowKey.split(SEPARATOR);

        if (paths.length == 0)
            return null;

        try {
            int childIndex = Integer.parseInt(paths[0]);
            if (childIndex >= searchRoot.getChildren().size())
                return null;

            searchRoot = searchRoot.getChildren().get(childIndex);

            if (paths.length == 1) {
                return searchRoot;
            } else {
                String relativeRowKey = rowKey.substring(rowKey.indexOf(SEPARATOR) + 1);

                return findTreeNode(searchRoot, relativeRowKey);
            }
        } catch (Exception e) {
            return null;
        }
    }
}
