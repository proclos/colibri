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

package com.proclos.colibriweb.modules.etl;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

import javax.swing.SwingConstants;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.primefaces.PrimeFaces;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.editors.BaseEditorETL;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ExecutionDetail;
import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.colibriweb.entity.etl.ExecutionMessage;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.etl.ETLDataUtil;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.MasterDataList;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.FilterDefinition;
import com.proclos.colibriweb.system.config.FilterGroup;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.OneMenuFilter;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.svg.GraphManager;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.model.SelectItem;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Named("executionModule")
@ViewScoped
public class ExecutionModule implements IModule<ExecutionInfo>, Serializable {

	private static final Logger log = LogManager.getLogger(ExecutionModule.class);

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	@Inject
	Instance<ExecutionInfoEditor> editorProvider;

	@Inject
	Instance<ExecutionInfoList> listProvider;

	protected ExecutionInfoEditor editor;
	protected ExecutionInfoList list;

	@Dependent
	protected static class ExecutionInfoList extends MasterDataList<ExecutionInfo> {

		@Override
		public Class<ExecutionInfo> getEntityClass() {
			return ExecutionInfo.class;
		}

		@Override
		protected void preRemove(ExecutionInfo instance, EntityManager manager) {
			manager.createQuery("delete from ExecutionMessage where executionInfo.id = :id").setParameter("id", instance.getId()).executeUpdate();
			manager.createQuery("delete from ExecutionDetail where executionInfo.id = :id").setParameter("id", instance.getId()).executeUpdate();
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<ExecutionInfo, ?> criteriaWrapper) {
			criteriaWrapper
					.addPredicate(AccessUtil.getAuthCriterion("component.project", getCurrentUser(), criteriaWrapper, getConfig().getScope(), true, true));
			criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("active"), true));
			super.applyCustomFilters(criteriaWrapper);
		}

		@Override
		public void initialize(ModuleConfig config) {
			super.initialize(config);
			globalProject.setContextChangeListener(ctx -> {
				setDirty();
				PrimeFaces.current().ajax().update(getName() + "Form");
			});
		}
	}

	@Dependent
	protected static class ExecutionInfoEditor extends BaseEditorETL<ExecutionInfo> {

		/** Executions are made by runs; the page without an id goes to the execution list. */
		@Override
		protected boolean createsWithoutId() {
			return false;
		}

		@Inject
		Instance<ExecutionMessageList> messagesProvider;

		@Inject
		Instance<ExecutionDetailList> detailsProvider;

		@Inject
		protected VariableModule variableModule;

		private com.proclos.etl.core.execution.Execution etlExecution;
		private ModuleConfig config;
		private String flowGraphXML;

		private ExecutionMessageList messages;
		private ExecutionDetailList details;
		private ExecutionDetailSummary detailSummary;

		/** The summary line above the details; null while the execution runs or has no details. */
		public ExecutionDetailSummary getDetailSummary() {
			ExecutionInfo info = getInstance();
			if (info == null || info.getId() == null || info.getStartDate() == null || info.getStopDate() == null) {
				return null;
			}
			if (detailSummary == null || !info.getId().equals(detailSummary.executionId())) {
				Long sum = getEntityManager().createQuery("select coalesce(sum(d.runtime), 0) from ExecutionDetail d where d.executionInfo.id = :id", Long.class)
						.setParameter("id", info.getId()).getSingleResult();
				long wall = java.time.Duration.between(info.getStartDate(), info.getStopDate()).toNanos() / 1000;
				detailSummary = new ExecutionDetailSummary(info.getId(), wall, sum == null ? 0 : sum);
			}
			return detailSummary.detailMicros() > 0 ? detailSummary : null;
		}

		/** A duration in microseconds for display: 850 ms, 12.4 s, 3 min 05 s. */
		public String duration(long micros) {
			long ms = micros / 1000;
			if (ms < 1000) {
				return ms + " ms";
			}
			if (ms < 60_000) {
				return String.format(java.util.Locale.ROOT, "%.1f s", ms / 1000.0);
			}
			return String.format(java.util.Locale.ROOT, "%d min %02d s", ms / 60_000, (ms / 1000) % 60);
		}

		@Override
		public Class<ExecutionInfo> getEntityClass() {
			return ExecutionInfo.class;
		}

		private ModuleConfig getMessageConfig() {
			ModuleConfig messageConfig = new ModuleConfig();
			messageConfig.setName("messages");
			messageConfig.setLabel("Messages");
			messageConfig.setScope(config.getScope());
			List<FilterDefinition> definitions = new ArrayList<FilterDefinition>();
			FilterDefinition all = new FilterDefinition();
			all.setName("All");
			all.setDefaultValue("true");
			definitions.add(all);
			FilterDefinition errors = new FilterDefinition();
			errors.setName("Error");
			errors.setCondition("intType < 201", true);
			definitions.add(errors);
			FilterDefinition warnings = new FilterDefinition();
			warnings.setName("Warn");
			warnings.setCondition("intType < 301", true);
			definitions.add(warnings);
			FilterDefinition infos = new FilterDefinition();
			infos.setName("Info");
			infos.setCondition("intType < 401", true);
			definitions.add(infos);
			FilterGroup<?> levelGroup = new OneMenuFilter<>("Level", definitions);
			messageConfig.getFilters().add(levelGroup);
			addSorterValues(messageConfig);
			return messageConfig;
		}

		/**
		 * modules.xml normally declares a module's sorterDefinition
		 * declaratively; this sub-list has no modules.xml entry of its own (it's
		 * assembled here, not looked up by ScopeProvider), so its sorter
		 * allowlist -- {@link ModuleList#isSortable(String)}'s membership check
		 * -- has to be built the same way, programmatically. One entry per
		 * {@code ExecutionMessage} {@code @UIDisplay(visible = true)} property:
		 * "timestamp" first, real/direct and never itself a rendered column, so
		 * {@link ModuleList#applyDefaultOrder} (which always takes the first
		 * sorterValues entry when nothing else has sorted yet) lands on "newest
		 * message first" before any header is clicked; "date" is the Time
		 * column's own display-property name, needed only so its header is
		 * clickable at all -- the actual query path still comes from its
		 * {@code @UIDisplay(sort = "timestamp")} delegate, the same mechanism
		 * {@code getName()}'s {@code sort = "executionInfo.name"} uses, since
		 * both Time and Component are derived/transient values with no
		 * directly sortable JPA attribute of their own.
		 */
		private void addSorterValues(ModuleConfig messageConfig) {
			addSorterValue(messageConfig, "timestamp", "Time", "desc");
			addSorterValue(messageConfig, "date", "Time", "desc");
			addSorterValue(messageConfig, "rawMessage", "Message", "asc");
			addSorterValue(messageConfig, "type", "Level", "asc");
			addSorterValue(messageConfig, "name", "Component", "asc");
		}

		private void addSorterValue(ModuleConfig messageConfig, String field, String label, String mode) {
			SelectItem item = new SelectItem();
			item.setValue(field);
			item.setLabel(label);
			item.setDescription(mode);
			messageConfig.getSorterValues().add(item);
		}

		private ModuleConfig getDetailConfig() {
			ModuleConfig detailConfig = new ModuleConfig();
			detailConfig.setName("details");
			detailConfig.setLabel("Details");
			detailConfig.setScope(config.getScope());
			List<FilterDefinition> definitions = new ArrayList<FilterDefinition>();
			FilterDefinition all = new FilterDefinition();
			all.setName("All");
			all.setDefaultValue("true");
			definitions.add(all);
			FilterDefinition extracts = new FilterDefinition();
			extracts.setName("Extracts");
			extracts.setCondition("scope = 'extracts'", true);
			definitions.add(extracts);
			FilterDefinition transforms = new FilterDefinition();
			transforms.setName("Transforms");
			transforms.setCondition("scope = 'transforms'", true);
			definitions.add(transforms);
			FilterDefinition loads = new FilterDefinition();
			loads.setName("Loads");
			loads.setCondition("scope = 'loads'", true);
			definitions.add(loads);
			FilterDefinition jobs = new FilterDefinition();
			jobs.setName("Jobs");
			jobs.setCondition("scope = 'jobs'", true);
			definitions.add(jobs);
			FilterGroup<?> componentGroup = new OneMenuFilter<>("Scope", definitions);
			detailConfig.getFilters().add(componentGroup);
			definitions = new ArrayList<FilterDefinition>();
			definitions.add(all);
			FilterGroup<?> typeGroup = new OneMenuFilter<>("Type", definitions);
			typeGroup.setField("type");
			detailConfig.getFilters().add(typeGroup);
			// as in addSorterValues: "runtime" first (longest first until a header is clicked), "runtimeText" the time
			// column's display-property name, sorted through its @UIDisplay(sort = "runtime")
			addSorterValue(detailConfig, "runtime", "time", "desc");
			addSorterValue(detailConfig, "runtimeText", "time", "desc");
			addSorterValue(detailConfig, "scope", "Scope", "asc");
			addSorterValue(detailConfig, "type", "Type", "asc");
			addSorterValue(detailConfig, "locator", "Component", "asc");
			addSorterValue(detailConfig, "inputCalls", "#in", "desc");
			addSorterValue(detailConfig, "outputCalls", "#out", "desc");
			addSorterValue(detailConfig, "processedInputRows", "-rows", "desc");
			addSorterValue(detailConfig, "processedOutputRows", "rows-", "desc");
			return detailConfig;
		}

		@Override
		public void instanceSelected() {
			super.instanceSelected();
			try {
				etlExecution = Executor.getInstance().getExecution(getInstance().getId());
			} catch (Exception e) {
				// execution not running any more
			}
			messages = messagesProvider.get();
			messages.setExecutionId(getInstance().getId());
			messages.initialize(getMessageConfig());
			details = detailsProvider.get();
			details.setExecutionId(getInstance().getId());
			details.initialize(getDetailConfig());
			setDataUtil(new ETLDataUtil(userSession.getCurrentUser(), getGlobalVariables()));
			getDataUtil().setEtlExecution(etlExecution);
			getLogPanel().setPanelExpanded(isExecuting());
		}

		protected Properties getGlobalVariables() {
			return variableModule.getAsProperties();
		}

		public List<Component> getComponentInList() {
			List<Component> result = new ArrayList<Component>();
			result.add(getInstance().getComponent());
			return result;
		}

		public com.proclos.etl.core.execution.Execution getExecution() {
			return etlExecution;
		}

		/**
		 * The state to show in the left settings panel. While the job is (still) live, this is the in-memory state mutated directly by the {@link Executor} - unlike
		 * {@link #getInstance()}, which is a JPA snapshot loaded once in {@link #instanceSelected()} and only refreshed on a full page reload, so it lags behind status transitions (e.g.
		 * Stopping/Interrupting) that the poll observes live but that don't finish the execution.
		 */
		public ExecutionInfo getDisplayState() {
			if (etlExecution != null && etlExecution.getExecutionState() instanceof ExecutionInfo live) {
				return live;
			}
			return getInstance();
		}

		public List<Project> getProjectInList() {
			List<Project> result = new ArrayList<Project>();
			result.add(getInstance().getComponent().getProject());
			return result;
		}

		protected void executionFinished(ExecutionState state) {
			reloadInstance();
		}

		public void checkMessages() {
			// Not gated on getDataUtil().isRunning(): every genuinely terminal status below (statusOK, statusWarnings, statusAborted,
			// statusStopped, statusInterrupted, statusErrors, statusFailed, statusInvalid) is already !isRunning() by the time it's observed, so
			// gating on it made the poll tick that finally notices completion skip this whole block - the run's last log messages and final
			// status were never shown. Messages are fetched once, unconditionally, before branching on status, so that final tick still drains
			// whatever is pending. reloadInstance() remains the fallback for when there's nothing (yet) to poll.
			if (getDataUtil() != null) {
				try {
					ExecutionState state = getDataUtil().getState();
					if (state != null) {
						updateLog(getDataUtil().getMessagesText());
						switch (state.getStatus()) {
						case statusOK: {
							this.addInfoMessage(ResultCodes.getString(state.getStatus()));
							executionFinished(state);
							break;
						}
						case statusWarnings: {
							this.addWarnMessage(ResultCodes.getString(state.getStatus()));
							executionFinished(state);
							break;
						}
						case statusStopping: // fallthrough
						case statusInterrupting: {
							this.addWarnMessage(ResultCodes.getString(state.getStatus()));
							break;
						}
						case statusAborted: // fallthrough
						case statusStopped: // fallthrough
						case statusInterrupted: {
							this.addWarnMessage(ResultCodes.getString(state.getStatus()));
							executionFinished(state);
							break;
						}
						case statusQueued: // fallthrough
						case statusRunning: {
							break;
						}
						case statusErrors: // fallthrough
						case statusFailed: // fallthrough
						case statusInvalid: {
							this.addErrorMessage(state.getFirstErrorMessage());
							executionFinished(state);
						}
						}
						return;
					}
				} catch (ExecutionException e) {
					this.addErrorMessage("Error getting execution results: " + Errors.describe(e));
					return;
				}
			}
			reloadInstance();
		}

		private void updateLog(String message) {
			String newMessages = StringEscapeUtils.escapeEcmaScript(message); // a string of the script below: any text has to fit
			if (!StringUtils.isEmpty(newMessages)) {
				PrimeFaces.current().executeScript("handleMessage('" + newMessages + "')");
			}
		}

		public boolean isExecuting() {
			return getDataUtil() != null && getDataUtil().isRunning();
		}

		public void reloadInstance() {
			PrimeFaces.current().executeScript("PF('executionPoll').stop()");
			redirect(getConfig().getPath() + "/edit.xhtml?id=" + getDataUtil().getEtlExecution().getKey());
			getDataUtil().setEtlExecution(null);
		}

		public String getActionTitle() {
			if (isExecuting()) {
				return "stop_circle";
			} else {
				return "restart_alt";
			}
		}

		public void stopExecution() {
			security.checkRestriction(getInstance(), Security.EDIT);
			try {
				getDataUtil().stopExecution();
			} catch (ExecutionException e) {
				addErrorMessage("Error stopping execution");
			}
		}

		public void restartExecution() {
			security.checkRestriction(getInstance(), Security.EDIT);
			try {
				getDataUtil().executeComponent(getEntity().getComponent().getId(),
						new Locator().add(getEntity().getProject()).add(getEntity().getType()).add(getEntity().getName()), null, false);
			} catch (Exception e) {
				log.error(e);
				addErrorMessage("Error restarting execution: " + Errors.describe(e));
			}
		}

		public void action() {
			if (isExecuting()) {
				stopExecution();
			} else {
				restartExecution();
				redirect(getConfig().getPath() + "/edit.xhtml?id=" + getDataUtil().getEtlExecution().getKey());
			}
		}

		public ModuleConfig getConfig() {
			return config;
		}

		public void setConfig(ModuleConfig config) {
			this.config = config;
		}

		public IModuleList<ExecutionMessage> getMessageModule() {
			return messages;
		}

		public IModuleList<ExecutionDetail> getDetailModule() {
			return details;
		}

		@Override
		public ExecutionInfo getEntity() {
			return getInstance();
		}

		@Override
		protected void buildExplorerTree(TreeNode<ITreeFilterable> root) {
			// do nothing
		}

		public String getFlowGraph() {
			if (flowGraphXML == null) {
				generateFlowGraph();
			}
			return flowGraphXML;
		}

		public void setFlowGraph(String flowGraphXML) {
			this.flowGraphXML = flowGraphXML;
		}

		public void generateFlowGraph() {
			try {
				IProject project = ConfigManager.getInstance().getProject(getEntity().getProject());
				Properties graphProperties = new Properties();
				graphProperties.setProperty("viewType", "all");
				graphProperties.setProperty("orientation", String.valueOf(SwingConstants.NORTH));
				graphProperties.setProperty("linkPrefix", "/system/resolvecomponent.xhtml?locator=");
				Locator componentLocator = new Locator().add(getEntity().getProject()).add(getEntity().getType()).add(getEntity().getName());
				setFlowGraph(GraphManager.getInstance().getSVG(project, componentLocator.toString(), graphProperties));
			} catch (Exception e) {
				log.warn("ExecutionModule.generateFlowGraph failed: " + Errors.describe(e), e);
				addErrorMessage(Messages.message("etl.flowgraph.failed") + ": " + Errors.describe(e));
			}
		}

	}

	@Dependent
	protected static class ExecutionDetailList extends MasterDataList<ExecutionDetail> {

		private Long executionId = -1l;
		private Long maxRuntime;

		@Override
		public Class<ExecutionDetail> getEntityClass() {
			return ExecutionDetail.class;
		}

		/** The time column's bar: a detail's runtime against the execution's longest one. */
		@Override
		public int barPercent(String column, ExecutionDetail item) {
			if (maxRuntime == null) {
				maxRuntime = getEntityManager().createQuery("select coalesce(max(d.runtime), 0) from ExecutionDetail d where d.executionInfo.id = :id", Long.class)
						.setParameter("id", executionId).getSingleResult();
			}
			long runtime = item.getRuntime() == null ? 0 : item.getRuntime();
			return maxRuntime == null || maxRuntime <= 0 ? 0 : (int) Math.round(100.0 * runtime / maxRuntime);
		}

		@Override
		protected void preRemove(ExecutionDetail instance, EntityManager enityManager) {
		}

		@Override
		public boolean allowDeactivate() {
			return false;
		}

		@Override
		public boolean allowActivate() {
			return false;
		}

		@Override
		public boolean allowDelete() {
			return false;
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<ExecutionDetail, ?> criteriaWrapper) {
			criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("executionInfo").get("id"), executionId));
			super.applyCustomFilters(criteriaWrapper);
		}

		public Long getExecutionId() {
			return executionId;
		}

		public void setExecutionId(Long executionId) {
			this.executionId = executionId;
			this.maxRuntime = null;
		}

	}

	@Dependent
	protected static class ExecutionMessageList extends MasterDataList<ExecutionMessage> {

		private Long executionId = -1l;

		@Override
		public Class<ExecutionMessage> getEntityClass() {
			return ExecutionMessage.class;
		}

		@Override
		protected void preRemove(ExecutionMessage instance, EntityManager enityManager) {
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<ExecutionMessage, ?> criteriaWrapper) {
			criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("executionInfo").get("id"), executionId));
			super.applyCustomFilters(criteriaWrapper);
		}

		@Override
		public boolean allowDeactivate() {
			return false;
		}

		@Override
		public boolean allowActivate() {
			return false;
		}

		@Override
		public boolean allowDelete() {
			return false;
		}

		public Long getExecutionId() {
			return executionId;
		}

		public void setExecutionId(Long executionId) {
			this.executionId = executionId;
		}

	}

	@Override
	public ExecutionInfoEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
			editor.setConfig(getModuleConfig());
		}
		return editor;
	}

	@Override
	public IModuleList<ExecutionInfo> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), this.getClass());
	}

	@Override
	public void init() {
	}

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.VIEW);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}

}
