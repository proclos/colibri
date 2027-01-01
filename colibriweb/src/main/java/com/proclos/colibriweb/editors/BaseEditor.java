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

import com.proclos.colibriweb.tags.ITaggable;
import java.util.function.Consumer;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;

import io.quarkus.logging.Log;

public abstract class BaseEditor<T extends IBaseEntity> extends EntityController<T> {

	// ---------------------------------------------------------------
	protected PanelHelper settingsPanel = null;

	// ---------------------------------------------------------------
	protected PanelHelper settingsEditor = null;
	// ---------------------------------------------------------------
	// ---------------------------------------------------------------
	protected Consumer<T> persistCallback = null;
	protected Consumer<T> deleteCallback = null;
	protected Consumer<Boolean> unsavedChangesCallback = null;

	private boolean unsavedChanges = false;
	// ---------------------------------------------------------------

	protected abstract T getEntity();

	protected boolean isShowSettingsPanel() {
		return true;
	}

	// ---------------------------------------------------------------
	public PanelHelper getSettingsPanel() {
		if (settingsPanel == null) {
			settingsPanel = new PanelHelper(isShowSettingsPanel(), null, "settingsPanel", "settingsPanel");
		}
		return settingsPanel;
	}

	// ---------------------------------------------------------------
	public void setSettingsPanel(PanelHelper settingsPanel) {
		this.settingsPanel = settingsPanel;
	}
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	public PanelHelper getSettingsEditor() {
		if (settingsEditor == null) {
			settingsEditor = new PanelHelper(false, null, "settingsEditor", "settingsEditor");
		}
		return settingsEditor;
	}

	// ---------------------------------------------------------------
	public void setSettingsEditor(PanelHelper settingsEditor) {
		this.settingsEditor = settingsEditor;
	}

	// ---------------------------------------------------------------
	// callbacks
	// ---------------------------------------------------------------
	public Consumer<T> getPersistCallback() {
		return persistCallback;
	}

	public void setPersistCallback(Consumer<T> persistCallback) {
		this.persistCallback = persistCallback;
	}

	public Consumer<T> getDeleteCallback() {
		return deleteCallback;
	}

	public void setDeleteCallback(Consumer<T> deleteCallback) {
		this.deleteCallback = deleteCallback;
	}

	public void callback(Consumer<T> callback, T arg) {
		if (callback != null) {
			callback.accept(arg);
		}
	}

	public String getSaveStateFilter() {
		return hasUnsavedChanges() ? "filter:  hue-rotate(90deg)" : "";
	}

	public boolean hasUnsavedChanges() {
		return unsavedChanges;
	}

	public void setUnsavedChanges(boolean unsavedChanges) {
		this.unsavedChanges = unsavedChanges;
		if (unsavedChangesCallback != null) {
			unsavedChangesCallback.accept(unsavedChanges);
		}
	}

	public Consumer<Boolean> getUnsavedChangesCallback() {
		return unsavedChangesCallback;
	}

	public void setUnsavedChangesCallback(Consumer<Boolean> unsavedChangesCallback) {
		this.unsavedChangesCallback = unsavedChangesCallback;
	}

	@Override
	protected ITaggable taggable() {
		return getEntity() instanceof ITaggable t ? t : null;
	}

	@Override
	protected void tagsChanged() {
		setUnsavedChanges(true);
	}

	public void initEditor() {
		setUnsavedChanges(false);
	}

	@Override
	protected void instanceSelected() {
		super.instanceSelected();
		initEditor();
	}

	/**
	 * Registers the project with the ETL backend (ConfigManager) if it isn't yet. Not for a new project without a name: it is
	 * registered when it is saved (until 2026-11-17 a new KJUB project logged "No Projectname is set!" and "Locator cannot be
	 * empty" here, and stayed unregistered, so its first connection's metadata failed: "Manager name … not valid").
	 */
	protected boolean checkETLReady(Project project) {
		if (project == null || project.getName() == null || project.getName().isBlank()) {
			return false;
		}
		try {
			if (ConfigManager.getInstance().getProjectManager().get(project.getName()) == null) {
				addToBackend(project);
			}
			return true;
		} catch (Exception e) {
			Log.error(e);
			return false;
		}
	}

	protected Element addToBackend(Project instance) throws Exception {
		Locator locator = new Locator().add(instance.getName());
		Element projectElement = instance.getETLXML();
		ConfigManager.getInstance().removeElement(locator);
		ConfigManager.getInstance().getProjectManager().remove(instance.getName());
		ConfigManager.getInstance().add(locator, projectElement);
		return projectElement;
	}

}
