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

public class PanelManager {

    private List<PanelHelper> panels = new ArrayList<>();
    private PanelHelper defaultPanel = null;

    public void addPanel(PanelHelper panel) {
        panels.add(panel);
    }

    public void setDefaultPanel(PanelHelper panel) {
        defaultPanel = panel;
    }

    public void onOpenPanel(PanelHelper panel) {
        if (panels.contains(panel)) {
            for (PanelHelper p : panels) {
                if (p != panel) {
                    p.setPanelExpanded(false);
                }
            }
        }
    }

    public void onClosePanel(PanelHelper panel) {
        if (panels.contains(panel)) {
            boolean existsOpen = false;
            for (PanelHelper p : panels) {
                if (p != panel && p.getExpanded()) {
                    existsOpen = true;
                    break;
                }
            }
            if (!existsOpen && defaultPanel != null) {
                defaultPanel.setPanelExpanded(true);
            }
        }
    }

}
