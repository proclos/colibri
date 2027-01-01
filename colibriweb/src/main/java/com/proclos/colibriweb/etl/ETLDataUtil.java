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

package com.proclos.colibriweb.etl;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.primefaces.model.StreamedContent;
import org.primefaces.model.TreeNode;

import com.proclos.colibriweb.ITreeFilterable;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.colibriweb.entity.etl.ExecutionMessage;
import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.StoreHelper;
import com.proclos.colibriweb.olap.LazyOlapTreeModel;
import com.proclos.colibriweb.system.ColibriStateManager;
import com.proclos.colibriweb.system.ExecutionLogInterceptor;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.util.ContextUtil;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.components.connection.processor.FileProcessor;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.connection.CSVDataDescriptor;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.execution.ResultCodes.DataTargets;
import com.proclos.etl.core.file.InlineInputStreamProvider;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.TreeViewProcessor;
import com.proclos.joc.IDimension;

import io.quarkus.arc.Arc;

public class ETLDataUtil {

	public static final Integer CALC_TIMEOUT = 10;

	private StoreHelper storeHelper;
	private Execution etlExecution;
	private Properties globalVariables;
	private ColibriUser user;
	private ITreeSource treeSource;
	private String format = Views.NONE.toString();
	private Map<String, Row> outputdescriptions = new HashMap<>();
	private StringBuilder lastLog = new StringBuilder();
	private Long lastMessageId;
	private IDimension treeManager = null;
	private LazyOlapTreeModel treeModel;
	private Integer sampleSize = 1000;
	private SelectOneMenuListSelector<String> sampleFormatSelector = null;

	private static final Logger log = LogManager.getLogger(ETLDataUtil.class);

	public ETLDataUtil(ColibriUser user, Properties globalVariables) {
		this.globalVariables = globalVariables;
		this.user = user;
	}

	private void addToBackend(Locator locator, Element element, ConfigManager configManager) throws ConfigurationException {
		if (Security.instance().hasManagePermission()) {
			configManager.add(locator, element);
			configManager.validate(locator);
		} else {
			log.info("Using original version of component for non-priviledged user.");
		}
	}

	public void invalidate() {
		etlExecution = null;
		storeHelper = null;
		treeSource = null;
		format = Views.NONE.toString();
		lastLog = new StringBuilder();
		lastMessageId = null;
		treeModel = null;
	}

	public Integer getSampleSize() {
		return sampleSize;
	}

	public void setSampleSize(Integer sampleSize) {
		this.sampleSize = sampleSize;
	}

	private IContext createDefaultExecutionContext(String project) throws ConfigurationException, CreationException, ComponentRuntimeException {
		return ContextUtil.createDefaultExecutionContext(project);
	}

	public String getComponentTypeName(Locator locator) {
		String managerName = locator.getManager();
		return managerName != null ? managerName.substring(0, managerName.length() - 1) : null;
	}

	protected void executablePreviewInitialized(IExecutable executable) {
		IView view = (IView) executable; // we ensure wrapping with view above (true)
		if (view != null && view.isTreeBased()) {
			treeSource = (ITreeSource) view;
		} else {
			etlExecution.getExecutionState().setDataTarget(DataTargets.CSV_PERSISTENCE);
		}
		executable.getParameter().setProperty("sample", String.valueOf(sampleSize));
	}

	public void calculatePreview(Long componentId, Locator locator, Element element) throws ETLCalculationException {
		invalidate();
		try (IContext c = createDefaultExecutionContext(locator.getRootName())) {
			if (element != null) {
				addToBackend(locator, element, c.getConfigManager());
			}
			etlExecution = Executor.getInstance().createData(locator, globalVariables, Views.NONE.toString(), true, c, user.getUsername());
			etlExecution.setInitializeCallback((IExecutable e) -> executablePreviewInitialized(e));
			etlExecution.getExecutionState().setDoneCallback((ExecutionState state) -> doneCallback(state));
			Long id = etlExecution.getKey();
			Executor.getInstance().addExecution(etlExecution);
			TaskController.instance().invokeExecution(componentId, id, getComponentTypeName(locator), false, false, user);
		} catch (Exception e) {
			throw new ETLCalculationException(e);
		}
	}

	public void calculateMetadata(Long componentId, Locator locator, Element element, String selector, int timeout) throws ETLCalculationException {
		invalidate();
		try (IContext c = createDefaultExecutionContext(locator.getRootName())) {
			if (element != null) {
				addToBackend(locator, element, c.getConfigManager());
			}
			Properties metadataProperties = new Properties();
			metadataProperties.setProperty("selector", selector);
			etlExecution = Executor.getInstance().createMetadata(locator, globalVariables, metadataProperties, c, user.getUsername());
			etlExecution.getExecutionState().setDoneCallback((ExecutionState state) -> doneCallback(state));
			Long id = etlExecution.getKey();
			Executor.getInstance().addExecution(etlExecution);
			TaskController.instance().invokeExecution(componentId, id, getComponentTypeName(locator), false, false, user).get(timeout, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new ETLCalculationException(e);
		}
	}

	public Row calculateOutputDescription(Long componentId, Locator locator, String format, int timeout) throws ETLCalculationException {
		invalidate();
		try (IContext c = createDefaultExecutionContext(locator.getRootName())) {
			etlExecution = Executor.getInstance().createOutputDescription(locator, globalVariables, format, c, user.getUsername());
			etlExecution.getExecutionState().setDoneCallback((ExecutionState state) -> outputDescriptionCallback(state));
			Long id = etlExecution.getKey();
			Executor.getInstance().addExecution(etlExecution);
			TaskController.instance().invokeExecution(componentId, id, getComponentTypeName(locator), false, false, user).get(timeout, TimeUnit.SECONDS); // wait max timeout seconds
			return etlExecution.getExecutionState().getMetadata();
		} catch (Exception e) {
			throw new ETLCalculationException(e);
		}
	}

	protected void executableRunInitialized(IExecutable executable) {
		if (executable instanceof ISource) {
			executable.getParameter().setProperty("sample", String.valueOf(200));
			executable.getParameter().setProperty("format", "pcwa");
		}
	}

	public void testComponent(Long componentId, Locator locator, Element element) throws ETLCalculationException {
		invalidate();
		try (IContext c = createDefaultExecutionContext(locator.getRootName())) {
			if (element != null) {
				addToBackend(locator, element, c.getConfigManager());
			}
			etlExecution = Executor.getInstance().createTest(locator, globalVariables, c, user.getUsername());
			etlExecution.setInitializeCallback((IExecutable e) -> executableRunInitialized(e));
			Long id = etlExecution.getKey();
			Executor.getInstance().addExecution(etlExecution);
			TaskController.instance().invokeExecution(componentId, id, getComponentTypeName(locator), false, false, user);
		} catch (Exception e) {
			throw new ETLCalculationException(e);
		}
	}

	public void executeComponent(Long componentId, Locator locator, Element element, boolean mailOnError) throws ETLCalculationException {
		invalidate();
		try (IContext c = createDefaultExecutionContext(locator.getRootName())) {
			if (element != null) {
				addToBackend(locator, element, c.getConfigManager());
			}
			etlExecution = Executor.getInstance().createExecution(locator, globalVariables, c, user.getUsername());
			etlExecution.setInitializeCallback((IExecutable e) -> executableRunInitialized(e));
			Long id = etlExecution.getKey();
			Executor.getInstance().addExecution(etlExecution);
			TaskController.instance().invokeExecution(componentId, id, getComponentTypeName(locator), true, mailOnError, user);
		} catch (Exception e) {
			throw new ETLCalculationException(e);
		}
	}

	private void outputDescriptionCallback(ExecutionState state) {
		if (state.getMetadata() != null) {
			outputdescriptions.put(getOutputKey(state.getName(), state.getMetadata().getName()), state.getMetadata());
		}
	}

	// this is called async
	private void doneCallback(ExecutionState state) {
		storeHelper = new StoreHelper();
		if (treeSource != null) {// tree based
			if (!Views.NONE.toString().equals(format)) {
				try {
					storeHelper.executeInternal(treeSource.initProcessor(new TreeViewProcessor(treeSource, Views.valueOf(format)), Facets.OUTPUT));
				} catch (Exception e) {
					log.error(Errors.describe(e), Errors.internal(e));
				}
			}
		} else { // table based
			try {
				switch (state.getDataTarget()) {
				case CSV_PERSISTENCE: {
					// a failed source has written no store, so there is no key
					StoreInfo store = state.getData() != null ? (StoreInfo) DatastoreManager.getInstance().get(state.getData()) : null;
					if (store != null) {
						IProcessor storeProcessor = store.getProcessor(sampleSize);
						storeHelper.setStore(store);
						storeHelper.executeInternal(storeProcessor);
					}
					break;
				}
				case CSV_INLINE: {
					IProcessor inlineCsvProcessor = new FileProcessor(new InlineInputStreamProvider(state.getData()), "inline", new CSVDataDescriptor());
					inlineCsvProcessor.initialize();
					storeHelper.executeInternal(inlineCsvProcessor);
				}
				default:
					break; // not implemented yet
				}
			} catch (Exception e) {
				log.error(Errors.describe(e), Errors.internal(e));
			}
		}
	}

	public String getFormat() {
		return format;
	}

	// this is called from UI format switch
	public void setFormat(String format) throws ComponentRuntimeException {
		this.format = format;
		if (storeHelper != null && treeSource != null && !Views.NONE.toString().equals(format)) {
			storeHelper.executeInternal(treeSource.initProcessor(new TreeViewProcessor(treeSource, Views.valueOf(format)), Facets.OUTPUT));
		}
	}

	public StoreHelper getStoreHelper() {
		return storeHelper;
	}

	public IDimension getTreeManager() {
		return treeSource != null ? treeSource.getTreeManager() : treeManager;
	}

	public void setTreeManager(IDimension treeManager) {
		this.treeManager = treeManager;
	}

	public LazyOlapTreeModel getTreeModel() {
		if (treeModel == null) {
			treeModel = new LazyOlapTreeModel(getTreeManager());
		}
		return treeModel;
	}

	public TreeNode<? extends ITreeFilterable> getPreviewTree() {
		return getTreeModel().getPreviewTree();
	}

	public boolean isExecuting() {
		return (etlExecution != null && etlExecution.isActive());
	}

	public void stopExecution() throws ExecutionException {
		if (etlExecution != null && !etlExecution.isFinished()) {
			Executor.getInstance().stop(etlExecution.getKey());
		}
	}

	public ExecutionState getState() throws ExecutionException {
		return etlExecution != null ? etlExecution.getExecutionState() : null;
	}

	public ExecutionTypes getExecutionType() {
		return etlExecution != null ? etlExecution.getExecutionType() : null;
	}

	public String getMessagesText() {
		try {
			ExecutionState state = getState();
			if (state == null || state.getId() == null) {
				return "";
			}
			if (!isRunning()) {
				// The run is over, so this may be the last read: hand every log record still waiting in OTel's batch queue (1 s export
				// delay) to the exporter first, or the run's last lines are not in the database yet and never shown.
				ExecutionLogInterceptor.flush();
			}
			List<ExecutionMessage> newMessages = Arc.container().instance(ColibriStateManager.class).get().getNewMessages(state.getId(),
					lastMessageId);
			if (newMessages.isEmpty()) {
				return "";
			}
			StringBuilder text = new StringBuilder();
			for (ExecutionMessage m : newMessages) {
				text.append(m.getMessage());
				if (text.charAt(text.length() - 1) != '\n') {
					text.append('\n');
				}
				lastMessageId = m.getId();
			}
			String messages = text.toString();
			lastLog.append(messages);
			return messages;
		} catch (Exception e) {
			log.warn("Failed to fetch execution log messages: " + Errors.describe(e), Errors.internal(e));
			return "";
		}
	}

	public String getLastLog() {
		return lastLog.toString();
	}

	public void setLastLog(String lastLog) {
		// nothing to do
	}

	public boolean isRunning() {
		return etlExecution != null && etlExecution.isActive();
	}

	public boolean hasData() {
		return ExecutionTypes.DATA.equals(getExecutionType()) || ExecutionTypes.METADATA.equals(getExecutionType());
	}

	public boolean isMetadata() {
		return ExecutionTypes.METADATA.equals(getExecutionType());
	}

	public void stop() throws ExecutionException {
		if (isExecuting()) {
			Executor.getInstance().stop(etlExecution.getKey());
		}
	}

	public String getOutputKey(String source, String format) {
		return source + (!StringUtils.isAllBlank(format) ? ":" + format : "");
	}

	public List<ComponentOutput> getOutputDescription(Component component, String format) {
		if (outputdescriptions.get(getOutputKey(component.getName(), format)) != null) {
			return component.createOutputDescriptionFromRow(outputdescriptions.get(getOutputKey(component.getName(), format)));
		} else {
			if (!StringUtils.isAllBlank(format)) {
				return component.createOutputDescriptionFromRow(calculateOutputDescription(component, format));
			}
			return new ArrayList<>(component.getOutputDescription());
		}
	}

	public Row calculateOutputDescription(Component component) {
		return calculateOutputDescription(component, null);
	}

	public Row calculateOutputDescription(Component component, String format) {
		if (component != null) {
			Locator locator = new Locator().add(component.getProject().getName()).add(getManagerName(component.getdType(), false)).add(component.getName());
			try {
				return calculateOutputDescription(component.getId(), locator, format, CALC_TIMEOUT);
			} catch (Exception e) {
				String message = Messages.message("etl.execution.failed") + ": " + e.getMessage();
				log.error(message, e);
			}
		}
		return null;
	}

	public String getManagerName(Integer dType, boolean asSources) {
		return ETLLocatorUtil.getManagerName(dType, asSources);
	}

	public String getComponentTypeName(Integer dType) {
		return ETLLocatorUtil.getComponentTypeName(dType);
	}

	public Execution getEtlExecution() {
		return etlExecution;
	}

	public void setEtlExecution(Execution etlExecution) {
		this.etlExecution = etlExecution;
	}

	public StreamedContent getPreviewXLSX() {
		if (getTreeManager() == null) {
			return getStoreHelper().getPreviewXLSX();
		} else {
			return getTreeModel().getPreviewXLSX();
		}
	}

	public StreamedContent getPreviewCSV() {
		if (getTreeManager() == null) {
			return getStoreHelper().getPreviewCSV();
		} else {
			return getTreeModel().getPreviewCSV();
		}
	}

	public List<String> getAvailableTreeViews() {
		List<String> result = new ArrayList<String>();
		for (IView.Views v : IView.Views.values()) {
			result.add(v.toString());
		}
		result.remove(Views.NONE.toString());
		result.remove(Views.FHWA.toString());
		result.add(0, Views.NONE.toString());
		return result;
	}

	public SelectOneMenuListSelector<String> getSampleFormatSelector() {
		if (sampleFormatSelector == null) {
			List<String> selectionRoot = new ArrayList<String>();
			selectionRoot.addAll(getAvailableTreeViews());
			List<String> selectionList = new ArrayList<String>();
			selectionList.add(format);
			sampleFormatSelector = new SelectOneMenuListSelector<String>(selectionList, selectionRoot);
		}
		return sampleFormatSelector;
	}

	public void setSampleFormatSelector(SelectOneMenuListSelector<String> sampleFormatSelector) {
		this.sampleFormatSelector = sampleFormatSelector;
	}

}
