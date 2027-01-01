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

import org.primefaces.PrimeFaces;

public class PanelHelper {

	public class PanelJsfHelper {
		// -------------------------------------------------------------------------
		private final String jsfIdSeperator = ":";
		private final String jsfWidgetSeperator = "-";
		// -------------------------------------------------------------------------
		private PanelJsfHelper parent = null;
		private String jsfId = null;
		private String jsfWidgetVar = null;
		// -------------------------------------------------------------------------

		public PanelJsfHelper(PanelJsfHelper parent, String jsfId, String jsfWidgetVar) {
			this.parent = parent;
			this.jsfId = jsfId;
			this.jsfWidgetVar = jsfWidgetVar;
		}

		// -------------------------------------------------------------------------
		public PanelJsfHelper getParent() {
			return parent;
		}

		// -------------------------------------------------------------------------
		public void setParent(PanelJsfHelper parent) {
			this.parent = parent;
		}
		// -------------------------------------------------------------------------

		// -------------------------------------------------------------------------
		public String getJsfId() {
			return jsfId;
		}

		// -------------------------------------------------------------------------
		public void setJsfId(String jsfId) {
			this.jsfId = jsfId;
		}

		// -------------------------------------------------------------------------
		public String getJsfIdPath() {
			if (parent != null) {
				return parent.getJsfIdPath() + jsfIdSeperator + jsfId;
			}
			return jsfId;
		}
		// -------------------------------------------------------------------------

		// -------------------------------------------------------------------------
		public String getJsfWidgetVar() {
			return jsfWidgetVar;
		}

		// -------------------------------------------------------------------------
		public void setJsfWidgetVar(String jsfWidgetVar) {
			this.jsfWidgetVar = jsfWidgetVar;
		}

		// -------------------------------------------------------------------------
		public String getJsfWidgetVarPath() {
			if (parent != null) {
				String ret = parent.getJsfWidgetVarPath();
				if (ret != null)
					return ret + jsfWidgetSeperator + jsfWidgetVar;
				else
					return jsfWidgetVar;
			}
			return jsfWidgetVar;
		}
		// -------------------------------------------------------------------------

	}

	private Boolean expanded = false;

	private String panelPath = null;
	private String widgetVar = null;

	private PanelJsfHelper jsfHelper = null;

	private Runnable closeCallback;
	private Runnable openCallback;

	private List<String> additionalUpdates = new ArrayList<>();

	public PanelHelper() {
		super();
	}

	public PanelHelper(Boolean expanded) {
		super();
		this.expanded = expanded;
	}

	public PanelHelper(Boolean expanded, PanelJsfHelper jsfHelper, String jsfId, String jsfWidgetVar) {
		super();
		this.expanded = expanded;
		this.jsfHelper = new PanelJsfHelper(jsfHelper, jsfId, jsfWidgetVar);
		panelPath = jsfId;
	}

	public void addUpdate(String update) {
		additionalUpdates.add(update);
	}

	public Boolean getExpanded() {
		return expanded;
	}

	public void setExpanded(Boolean expanded) {
		this.expanded = expanded;
		if (!expanded) {
			notifyClose();
		}
		if (expanded) {
			notifyOpen();
		}
	}

	public void toggleExpanded() {
		setPanelExpanded(!expanded);
	}

	// -------------------------------------------------------------------------
	// public String getPanelPath()
	// -------------------------------------------------------------------------
	// panelPath takes the clientId of the Panel
	// used for panelUpdates
	// -------------------------------------------------------------------------
	public String getPanelPath() {
		return panelPath;
	}

	// -------------------------------------------------------------------------
	public void setPanelPath(String panelPath) {
		this.panelPath = panelPath;
	}

	// -------------------------------------------------------------------------
	public void updateContent() {
		if (panelPath != null) {
			PrimeFaces.current().ajax().update(panelPath);
		}
	}
	// -------------------------------------------------------------------------

	// -------------------------------------------------------------------------
	// public String getWidgetVar()
	// -------------------------------------------------------------------------
	// widgetVar takes the widtgetVar of the Panel
	// used for expand/collapse
	// -------------------------------------------------------------------------
	public String getWidgetVar() {
		return widgetVar;
	}

	// -------------------------------------------------------------------------
	public void setWidgetVar(String widgetVar) {
		this.widgetVar = widgetVar;
	}

	// -------------------------------------------------------------------------
	public String getClientWidgetVar() {
		if (jsfHelper != null) {
			return jsfHelper.getJsfWidgetVarPath();
		}
		return null;
	}

	// -------------------------------------------------------------------------
	public void setPanelExpanded(Boolean expanded) {
		if (jsfHelper != null) {
			panelPath = jsfHelper.getJsfIdPath();
			widgetVar = jsfHelper.getJsfWidgetVarPath();
		}
		String script = null;
		boolean wasExpanded = this.expanded;
		boolean stateChanged = false;
		if (this.expanded) {
			if (!expanded) {
				this.expanded = false;
				stateChanged = true;
				if (widgetVar != null) {
					script = "if (typeof PF('" + widgetVar + "') !== 'undefined' && PF('" + widgetVar + "') != null) { PF('" + widgetVar + "').close();}";
				}
			}
		} else {
			if (expanded) {
				this.expanded = true;
				stateChanged = true;

				if (widgetVar != null) {
					script = "if (typeof PF('" + widgetVar + "') !== 'undefined' && PF('" + widgetVar + "') != null) {PF('" + widgetVar + "').show();}";
				}
			}
		}
		// first let other panels close
		if (expanded && !wasExpanded) {
			notifyOpen();
		}
		// now open or close the panel
		if (script != null) {
			PrimeFaces.current().executeScript(script);
		}
		// now let other panels react to the close
		if (!expanded && wasExpanded) {
			notifyClose();
		}
		if ((stateChanged || expanded) && panelPath != null) {
			updateContent();
		}
	}
	// -------------------------------------------------------------------------

	protected void notifyClose() {
		if (closeCallback != null) {
			closeCallback.run(); // we always reset some property to NULL here.
		}
		for (String update : additionalUpdates) {
			PrimeFaces.current().ajax().update(update);
		}
	}

	protected void notifyOpen() {
		if (openCallback != null) {
			openCallback.run();
		}
		for (String update : additionalUpdates) {
			PrimeFaces.current().ajax().update(update);
		}
	}

	public Runnable getCloseCallback() {
		return closeCallback;
	}

	public void setCloseCallback(Runnable closeCallback) {
		this.closeCallback = closeCallback;
	}

	public Runnable getOpenCallback() {
		return openCallback;
	}

	public void setOpenCallback(Runnable openCallback) {
		this.openCallback = openCallback;
	}

}
