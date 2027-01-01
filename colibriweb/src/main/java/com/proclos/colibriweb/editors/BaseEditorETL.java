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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.primefaces.model.DefaultTreeNode;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.colibriweb.etl.ETLDataUtil;
import com.proclos.colibriweb.system.config.CurrentProject;

import jakarta.inject.Inject;

public abstract class BaseEditorETL<T extends IBaseEntity> extends BaseEditor<T> {

	@Inject
	protected CurrentProject globalProject;

	// ---------------------------------------------------------------
	protected PanelHelper flowGraphPanel = null;
	protected PanelHelper xmlEditor = null;
	protected PanelHelper logPanel = null;
	protected PanelHelper historyPanel = null;
	protected Logger log = LogManager.getLogger(BaseEditorETL.class);
	private ETLDataUtil dataUtil;
	private Map<String, SelectOneMenuListSelector<ComponentOutput>> outputDescription = new HashMap<>();
	private TreeNode<ITreeFilterable> explorerTree = null;

	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	public TreeNode<ITreeFilterable> getExplorerTree() {
		if (explorerTree == null) {
			explorerTree = new DefaultTreeNode<>("root", null, null);
			buildExplorerTree(explorerTree);
		}
		return explorerTree;
	}

	// ---------------------------------------------------------------
	public void setExplorerTree(TreeNode<ITreeFilterable> explorerTree) {
		this.explorerTree = explorerTree;
	}

	// ---------------------------------------------------------------
	protected abstract void buildExplorerTree(TreeNode<ITreeFilterable> root);

	public ETLDataUtil getDataUtil() {
		return dataUtil;
	}

	public void setDataUtil(ETLDataUtil dataUtil) {
		this.dataUtil = dataUtil;
	}

	@Override
	public PanelHelper getSettingsEditor() {
		if (settingsEditor == null) {
			super.getSettingsEditor();
			settingsEditor.setExpanded(true);
		}
		return settingsEditor;
	}

	// ---------------------------------------------------------------
	public PanelHelper getFlowGraphPanel() {
		if (flowGraphPanel == null) {
			flowGraphPanel = new PanelHelper(true, null, "flowGraph", "flowGraph");
		}
		return flowGraphPanel;
	}

	// ---------------------------------------------------------------
	public void setFlowGraphPanel(PanelHelper flowGraphPanel) {
		this.flowGraphPanel = flowGraphPanel;
	}

	// ---------------------------------------------------------------
	/** The generated documentation of the edited object (etl.documentation), relative to the application; null for none. */
	public String getDocumentationUrl() {
		return null;
	}

	// ---------------------------------------------------------------
	public PanelHelper getLogPanel() {
		if (logPanel == null) {
			logPanel = new PanelHelper(false, null, "logPanel", "logPanel");
		}
		return logPanel;
	}

	public void setLogPanel(PanelHelper logPanel) {
		this.logPanel = logPanel;
	}

	public void calculateOutputDescription(Component source) {
		calculateOutputDescription(source, null);
	}

	public void calculateOutputDescription(Component source, String format) {
		if (source != null) {
			source = getEntityManager().find(Component.class, source.getId());
			List<ComponentOutput> output = source.createOutputDescriptionFromRow(dataUtil.calculateOutputDescription(source, format));
			outputDescription.put(dataUtil.getOutputKey(source.getName(), format), new SelectOneMenuListSelector<>(new ArrayList<>(), output));
			getOutputDescription(source, format);
		}
	}

	public SelectOneMenuListSelector<ComponentOutput> getOutputDescription(Component source, String format) {
		if (source != null) {
			SelectOneMenuListSelector<ComponentOutput> result = outputDescription.get(dataUtil.getOutputKey(source.getName(), format));
			if (result == null) {
				source = getEntityManager().find(Component.class, source.getId());
				List<ComponentOutput> output = dataUtil.getOutputDescription(source, format);
				result = new SelectOneMenuListSelector<>(new ArrayList<>(), output);
				outputDescription.put(dataUtil.getOutputKey(source.getName(), format), result);
			}
			return result;
		}
		return new SelectOneMenuListSelector<ComponentOutput>(new ArrayList<>(), new ArrayList<>());
	}

	public void clearOutputDescription() {
		outputDescription.clear();
	}

	@Override
	public void initEditor() {
		super.initEditor();
		explorerTree = null;
		clearOutputDescription();
	}

	// ---------------------------------------------------------------
	public PanelHelper getHistoryPanel() {
		if (historyPanel == null) {
			historyPanel = new PanelHelper(false, null, "historyPanel", "historyPanel");
		}
		return historyPanel;
	}

	// ---------------------------------------------------------------
	public void setHistoryPanel(PanelHelper historyPanel) {
		this.historyPanel = historyPanel;
	}

}
