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

package com.proclos.colibriweb.editors.olap;

import static org.omnifaces.util.Messages.addGlobalWarn;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import com.proclos.colibriweb.tags.ITaggable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

import org.jdom2.JDOMException;
import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.etl.IEntityEditor;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache.DynamicsData;
import com.proclos.colibriweb.olap.DynamicElementCalculator;
import com.proclos.colibriweb.olap.DynamicForrest;
import com.proclos.colibriweb.olap.ElementSelectionHandler;
import com.proclos.colibriweb.olap.LazyOlapTreeModel;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapTimeUtil;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.colibriweb.olap.TimeCompareElement;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.util.UIMessageBuffer;
import com.proclos.colibriweb.util.calendar.CalendarEdit;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.tree.ElementAttribute;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.persistence.EntityManager;

public abstract class DynamicAccessUI<T extends IDynamicAccess> extends EntityController<T> implements IEntityEditor<T> {

	private static final Logger log = LogManager.getLogger(DynamicAccessUI.class);

	private T element;
	private DynamicDimension dim;

	private SelectOneMenuListSelector<IAttribute> attributeSelector;
	private SelectOneMenuListSelector<IElement.ElementOperation> operationSelector;
	private SelectOneMenuListSelector<Boolean> consolidatesSelector;
	private SelectOneMenuListSelector<String> orderPropertySelector;
	private SelectOneMenuListSelector<ElementExpansion> forceOpenSelector;
	private SelectOneMenuListSelector<Integer> levelOpenSelector;

	private ElementBuilder elementBuilder = null;
	private ElementRestBuilder elementRestBuilder = null;
	private TimeCompareElement timeCompareElement = null;
	private RankingBuilder rankingBuilder = null;

	private CalendarEdit calendarEdit = null;
	private Map<IDynamicAccess, CompletableFuture<ITreeManager>> localDynData;
	private IDimension restrictedDimension;
	private ApplyCallback<T> applyCallback;
	private LazyOlapTreeModel previewTreeModel;
	private PanelHelper panel;
	protected String cloneName;

	public DynamicAccessUI() {
	}

	@Override
	public void clear() {
		super.clear();
		attributeSelector = null;
		operationSelector = null;
		consolidatesSelector = null;
		orderPropertySelector = null;
		forceOpenSelector = null;
		levelOpenSelector = null;
		elementBuilder = null;
		elementRestBuilder = null;
		timeCompareElement = null;
		rankingBuilder = null;
		calendarEdit = null;
		previewTreeModel = null;
		cloneName = null;
	}

	public void initEditor(DynamicDimension dim) throws ComponentRuntimeException {
		if (dim != null && !Objects.equals(this.dim, dim)) {
			this.dim = new DynamicDimension(dim); // shallow clone with new selection handler
			this.restrictedDimension = dim.getDimension();
			String dimChacheKey = dim.getManagedDimension().getDynCacheKey();
			if (!getInstance().isLocal()) {
				DynamicsData dynData = dim.getManagedDimension().getConnection().getDynamicElementCache().get(dimChacheKey, dim.getManagedDimension(),
						dim.getManagedDimension().getOlapDimension());
				localDynData = dynData.getDynamics();
				refresh();
			} else {
				localDynData = new HashMap<>();
				for (ITreeManager manager : dim.getDynamicForrest().getAll()) {
					if (manager.getName().startsWith(getInstance().getTreeName().substring(0, 1))) { // we are local according to prefix
						Optional<DynamicElement> dynElement = dim.getManagedDimension().getDynamicElementById(manager.getId());
						if (dynElement.isPresent()) {
							localDynData.put(dynElement.get(), CompletableFuture.completedFuture(manager));
						}
					}
				}
				invalidateLocalCache(getElement());
			}
		}
	}

	protected PanelHelper getPanel() {
		return panel;
	}

	protected void setPanel(PanelHelper panel) {
		this.panel = panel;
	}

	protected abstract T getShadowCopy();

	protected abstract void applyShadowCopy();

	public abstract String getPrefix();

	public void invalidateLocalCache(IDynamicAccess element) {
		try {
			previewTreeModel = null;
			localDynData.remove(element);
			if (element.getType().isBasic()) {
				localDynData.put(element, CompletableFuture.supplyAsync(() -> element.getTree(restrictedDimension, dim.getDynamicForrest().getIdGenerator()),
						Executor.getCpuPool()));
			} else {
				DynamicElementCalculator calculator = new DynamicElementCalculator();
				List<CompletableFuture<ITreeManager>> basics = localDynData.keySet().stream().filter(k -> k.getType().isBasic()).map(k -> localDynData.get(k))
						.collect(Collectors.toList());
				switch (element.getType()) {
				case ALL_THE_REST:
					localDynData.put(element,
							CompletableFuture.supplyAsync(
									() -> calculator.calculateRestElement(element, basics, restrictedDimension, dim.getDynamicForrest().getIdGenerator()),
									Executor.getCpuPool()));
					break;
				case COMPOSITION:
					localDynData.put(element,
							CompletableFuture.supplyAsync(
									() -> calculator.calculateCompositeElement(element, basics, restrictedDimension, dim.getDynamicForrest().getIdGenerator()),
									Executor.getCpuPool()));
					break;
				default:
					break;
				}

			}
		} catch (Exception e) {
			log.warn("Local dynamic element cache not invalidated: " + Errors.describe(e), e);
		}
	}

	protected void checkProjection() {
	}

	public CalendarEdit getCalendarEdit() throws ComponentRuntimeException, ConfigurationException, IOException, JDOMException {
		if (calendarEdit == null && getElement() != null) {
			DynamicForrest forrest = new DynamicForrest(restrictedDimension, dim.getDynamicForrest().getIdGenerator(), new ElementSelectionHandler());
			forrest.setPrefix(getPrefix()); // we create a global dynamic element here
			OlapTimeUtil timeUtil = new OlapTimeUtil(element.getDimension(), forrest, null, getOperationSelector().getSelection());
			timeUtil.setMessageBuffer(new UIMessageBuffer());
			String config = getElement().getScript();
			timeUtil.setExtName(getElement().getName());
			calendarEdit = CalendarEdit.fromScript(timeUtil, config);
			if (calendarEdit.getWarningMessage() != null) {
				addGlobalWarn(calendarEdit.getWarningMessage()); // saving writes today for what could not be read
			}
			calendarEdit.setChangeListener(() -> refresh());
			if (timeUtil.isProjectionAllowed()) {
				timeUtil.getProjectionSelector().setSelectCallback(() -> checkProjection());
			}
			refresh(); // apply calendar defaults.
		}
		return calendarEdit;
	}

	public void setCalendarEdit(CalendarEdit calendarEdit) {
		this.calendarEdit = calendarEdit;
	}

	public void refresh() {
		refresh(true);
	}

	public ITreeManager getDynamicTree() {
		ITreeManager itm = null;
		try {
			CompletableFuture<ITreeManager> future = localDynData.get(element);
			if (future != null) {
				itm = future.get();
			}
		} catch (ExecutionException ee) {
			if (element.getMessageBuffer() != null) {
				element.getMessageBuffer().flush(); // we are sync again. flush UI messages
			}
			error("Failed to calculate Dynamic Element", ee);
			log.warn("DynamicAccessUI.getDynamicTree failed: " + Errors.describe(ee), ee);
		} catch (InterruptedException ie) {
			Thread.currentThread().interrupt();
		}
		return itm;
	}

	public LazyOlapTreeModel getPreviewTreeModel() {
		if (previewTreeModel == null && isManaged()) {
			try {
				IDimension manager = getDynamicTree();
				if (manager == null) {
					manager = dim.getDimension();
				}
				previewTreeModel = new LazyOlapTreeModel(manager);
				AttributePiece ts = new AttributePiece(getAttributeSelector().getSelection().getName());
				SyntheticAttribute att = new SyntheticAttribute(-1l, "Result", Arrays.asList(ts), manager, false, "");
				previewTreeModel.setAttribute(att);
			} catch (Exception e) {
				previewTreeModel = new LazyOlapTreeModel(new TreeManager("error"));
				error("Failed to initialize LazyOlapTreeModel", e);
			}
		}
		return previewTreeModel;
	}

	public LazyOlapTreeModel getResultTreeModel() {
		return new LazyOlapTreeModel(getDynamicTree());
	}

	public ITreeManager refresh(boolean invalidate) {
		if (invalidate) {
			updateFromProvider(true);
			invalidateLocalCache(element);
		}

		ITreeManager itm = getDynamicTree();
		if (itm != null) {
			refreshUI();
		}
		return itm;
	}

	protected abstract void refreshUI();

	public abstract void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException;

	protected IElementAccessProvider getUpdateProvider() {
		try {
			switch (element.getType()) {
			case FILTER:
				return getFilterBuilder();
			case EXPLICIT:
				return getElementBuilder();
			case COMPOSITION: // fallthrough
			case ALL_THE_REST:
				return getElementRestBuilder();
			case TIMECOMPARE:
				return getTimeCompareBuilder();
			case RANKING:
				return getRankingBuilder();
			case TIME:
				return getCalendarEdit();
			default:
				return null;
			}
		} catch (Exception e) {
			log.warn("DynamicAccessUI.getUpdateProvider failed: " + Errors.describe(e), e);
			return null; // TODO THIS WILL BREAK
		}
	}

	public abstract void handleFilterParent(ElementAccess ea);

	protected abstract T saveEntity(EntityManager manager, T entity);

	protected void updateFromProvider(boolean allowNameAutoUpdate) {
		IElementAccessProvider updateProvider = getUpdateProvider();
		if (updateProvider != null) {
			updateProvider.save(this, allowNameAutoUpdate);
			for (ElementAccess ea : element.getElementFilters()) {
				handleFilterParent(ea);
			}
		}
	}

	public void closeDialog() {
		// nothing to do
	}

	public T getElement() {
		return element;
	}

	public void setElement(T element) {
		this.element = element;
	}

	public List<String> getAvailableSortProperties() {
		List<String> result = new ArrayList<>();
		result.add(":element");
		result.addAll(dim.getAvailableAttributes(false, false));
		return result;
	}

	@Deprecated
	public Boolean getVisible() {
		return element.getVisible();
	}

	@Deprecated
	public void setVisible(Boolean visible) {
		element.setVisible(visible);
	}

	// ---------------------------------------------------------------------
	public void onElementTypeChanged() {

		elementBuilder = null;
		elementRestBuilder = null;
		rankingBuilder = null;
		calendarEdit = null;

		// --- feature #830 ---------------------------------
		element.setScript(null);
		operationSelector = null;
		refresh(true);

	}
	// ---------------------------------------------------------------------

	protected IAttribute findDefaulAttribute(IAttribute dimensionAttribute, List<IAttribute> availableAttributes, IAttribute elementAttribute) {
		if (dimensionAttribute != null && !ElementType.ELEMENT_DYNAMIC.equals(dimensionAttribute.getType())) {
			return dimensionAttribute;
		}
		for (IAttribute a : availableAttributes) {
			if ("name".equalsIgnoreCase(a.getName())) {
				return a;
			}
		}
		return elementAttribute;
	}

	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<IAttribute> getAttributeSelector() {
		if (attributeSelector == null) {
			List<String> availableAttributes = dim.getAvailableAttributes(false, false);
			List<IAttribute> attributes = availableAttributes.stream().map(a -> dim.getAttributeByName(a)).collect(Collectors.toList());
			IAttribute elementAttribute = new ElementAttribute("select Attribute", dim.getFriendlyName());
			attributes.add(0, elementAttribute);
			attributeSelector = new SelectOneMenuListSelector<IAttribute>(new ArrayList<>(), attributes);
			attributeSelector.getSelectionList().add(findDefaulAttribute(dim.getSelectionHandler().getAttribute(), attributes, elementAttribute));
			attributeSelector.setSelectCallback(() -> onFilterAttributeChanged());
		}
		return attributeSelector;
	}

	public void setAttributeSelector(SelectOneMenuListSelector<IAttribute> attributeSelector) {
		this.attributeSelector = attributeSelector;
	}

	public void onFilterAttributeChanged() {
		getPreviewTreeModel().getAttribute()
				.setValueList(Arrays.asList(new AttributePiece(getAttributeSelector().getSelection().getName())));
		getPreviewTreeModel().updateAttribute(); // force reinit
		getPreviewTreeModel().getTreeFilter().setFilter(null);
		refresh(false);
	}

	// ---------------------------------------------------------------------
	// public SelectOneMenuListSelector<..> getOperationSelector()
	// ---------------------------------------------------------------------
	// Selector for Operation-dropDown, configurationPanel
	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<IElement.ElementOperation> getOperationSelector() {
		if (operationSelector == null) {
			if (element instanceof DynamicElement) {
				DynamicElement de = (DynamicElement) element;
				List<IElement.ElementOperation> availableOperations = new ArrayList<>();
				availableOperations.addAll(de.getAvailableOperations());
				operationSelector = new SelectOneMenuListSelector<IElement.ElementOperation>(new ArrayList<>(), availableOperations);
				operationSelector.getSelectionList().add(de.getOperation());
			}
		}
		return operationSelector;
	}

	// ---------------------------------------------------------------------
	public void setOperationSelector(SelectOneMenuListSelector<IElement.ElementOperation> operationSelector) {
		this.operationSelector = operationSelector;
	}

	// ---------------------------------------------------------------------
	public void onElementOperationChanged() {
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// public SelectOneMenuListSelector<..> getOrderPropertySelector()
	// ---------------------------------------------------------------------
	// Selector for Order-dropDown,
	// ---------------------------------------------------------------------
	public SelectOneMenuListSelector<String> getOrderPropertySelector() {
		if (orderPropertySelector == null) {
			if (element instanceof DynamicElement) {
				DynamicElement de = (DynamicElement) element;
				List<String> availableProperties = new ArrayList<>();
				availableProperties.addAll(getAvailableSortProperties());
				orderPropertySelector = new SelectOneMenuListSelector<String>(new ArrayList<>(), availableProperties);
				orderPropertySelector.getSelectionList().add(de.getOrderProperty());
			}
		}
		return orderPropertySelector;
	}

	// ---------------------------------------------------------------------
	public void setOrderPropertySelector(SelectOneMenuListSelector<String> orderPropertySelector) {
		this.orderPropertySelector = orderPropertySelector;
	}

	// ---------------------------------------------------------------------
	public void onOrderPropertyChanged() {
		refresh(true);
	}
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// no event parameter: the panel calls it without one, and PrimeFaces then retries with the event on a new expression that
	// has lost the panel's ui:param "element" (Target Unreachable, identifier element resolved to null)
	public void onOrderModeChanged() {
		refresh(true);
	}
	// ---------------------------------------------------------------------

	public SelectOneMenuListSelector<Boolean> getConsolidatesSelector() {
		if (consolidatesSelector == null) {
			if (element instanceof DynamicElement) {
				DynamicElement de = (DynamicElement) element;
				List<Boolean> calcConsolidates = new ArrayList<>();
				calcConsolidates.add(true);
				calcConsolidates.add(false);
				consolidatesSelector = new SelectOneMenuListSelector<Boolean>(new ArrayList<>(), calcConsolidates);
				consolidatesSelector.getSelectionList().add(de.getCalcConsolidates());
			}
		}
		return consolidatesSelector;
	}

	public void setConsolidatesSelector(SelectOneMenuListSelector<Boolean> consolidatesSelector) {
		this.consolidatesSelector = consolidatesSelector;
	}

	public void onElementConsolidatesChanged() {
	}

	public void onShowSumChanged() {
		refresh(true);
	}

	public SelectOneMenuListSelector<Integer> getLevelOpenSelector() {
		if (levelOpenSelector == null) {
			if (element instanceof DynamicElement) {
				DynamicElement de = (DynamicElement) element;
				List<Integer> availableLevels = new ArrayList<>();
				for (Integer i = 0; i < 10; i++) {
					availableLevels.add(i);
				}
				levelOpenSelector = new SelectOneMenuListSelector<Integer>(new ArrayList<>(), availableLevels);
				levelOpenSelector.getSelectionList().add(de.getLevelOpen());
			}
		}
		return levelOpenSelector;
	}

	public void setLevelOpenSelector(SelectOneMenuListSelector<Integer> levelOpenSelector) {
		this.levelOpenSelector = levelOpenSelector;
	}

	public void onLevelOpenChanged() {
		refresh(false);
	}

	public SelectOneMenuListSelector<ElementExpansion> getForceOpenSelector() {
		if (forceOpenSelector == null) {
			List<ElementExpansion> availableModes = new ArrayList<>();
			availableModes.addAll(Arrays.asList(ElementExpansion.values()));
			forceOpenSelector = new SelectOneMenuListSelector<ElementExpansion>(new ArrayList<>(), availableModes);
			forceOpenSelector.getSelectionList().add(element.getExpansion());
		}
		return forceOpenSelector;
	}

	public void setForceOpenSelector(SelectOneMenuListSelector<ElementExpansion> forceOpenSelector) {
		this.forceOpenSelector = forceOpenSelector;
	}

	public void onForceOpenChanged() {
		refresh(false);
	}

	public ElementBuilder getElementBuilder() {
		if (elementBuilder == null && isManaged()) {
			elementBuilder = new ElementBuilder(dim, LocaleUtil.DEFAULT_NUMBERFORMAT, LocaleUtil.getDefaultLanguage(), getPrefix(), getAttributeSelector());
			if (DynamicType.EXPLICIT.equals(getElement().getType())) {
				ITreeManager manager = getDynamicTree();
				if (manager != null) {
					IElement e = manager.getElementByName(getElement().getTreeName());
					elementBuilder.setActiveSyntheticElement(e);
				}
			}
			elementBuilder.setMinFilterDigits(2);
			elementBuilder.setChangeListener(() -> refresh());
		}
		return elementBuilder;
	}

	public void setElementBuilder(ElementBuilder elementBuilder) {
		this.elementBuilder = elementBuilder;
	}

	private Double findWeight(List<ElementAccess> rules, String name, Long id) {
		for (ElementAccess a : rules) {
			if (name.equals(a.getValue()) || String.valueOf(id).equals(a.getAttribute())) {
				return a.getWeight();
			}
		}
		return null;
	}

	public ElementRestBuilder getElementRestBuilder() {
		if (elementRestBuilder == null && isManaged()) {
			elementRestBuilder = new ElementRestBuilder(dim, LocaleUtil.DEFAULT_NUMBERFORMAT, LocaleUtil.getDefaultLanguage(), getPrefix(),
					getAttributeSelector());
			if (!getElement().getType().isBasic()) {
				String name = getElement().getName() != null ? getElement().getName() : getElement().getType().getLabel();
				Set<String> dynElementNames = getElement().getElementFilters().stream().map(ea -> ea.getValue()).collect(Collectors.toSet());
				Set<String> dynElementIds = getElement().getElementFilters().stream().map(ea -> ea.getAttribute()).collect(Collectors.toSet());
				ITreeManager manager = new TreeManager(name);
				IElement root = manager.addBaseElement(name, IElement.ElementType.ELEMENT_DYNAMIC);
				for (ITreeManager dynManager : getDynamicDimension().getDynamicForrest().getAll()) {
					if (dynElementNames.contains(dynManager.getName()) || dynElementIds.contains(String.valueOf(dynManager.getId()))) {
						ITreeElement child = manager.addBaseElement(dynManager.getName(), IElement.ElementType.ELEMENT_STRING, dynManager.getId());
						manager.addConsolidation(root, child, findWeight(getElement().getElementFilters(), dynManager.getName(), dynManager.getId()));
					}
				}
				elementRestBuilder.setActiveSyntheticElement(root);
			}
			elementRestBuilder.setMinFilterDigits(2);
			elementRestBuilder.setChangeListener(() -> refresh());
		}
		return elementRestBuilder;
	}

	public void setElementRestBuilder(ElementRestBuilder elementRestBuilder) {
		this.elementRestBuilder = elementRestBuilder;
	}

	public TimeCompareElement getTimeCompareBuilder() {
		if (timeCompareElement == null) {
			timeCompareElement = new TimeCompareElement(dim, getElement().getScript(), getElement().getOperation());
			timeCompareElement.setChangeListener(() -> refresh());
		}
		return timeCompareElement;
	}

	/** The form of a ranking element (type RANKING). */
	public RankingBuilder getRankingBuilder() {
		if (rankingBuilder == null) {
			rankingBuilder = new RankingBuilder(dim, getElement().getScript());
			rankingBuilder.setChangeListener(() -> refresh());
		}
		return rankingBuilder;
	}

	public void setTimeCompareBuilder(TimeCompareElement timeCompareBuilder) {
		this.timeCompareElement = timeCompareBuilder;
	}

	public abstract FilterBuilder<T> getFilterBuilder();

	@Override
	protected ITaggable taggable() {
		return getEntity() instanceof ITaggable t ? t : null;
	}

	@Override
	public T getEntity() {
		return getElement();
	}

	protected boolean isValid() {
		try {
			return element.getName() != null && localDynData.containsKey(element) && !localDynData.get(element).get().getElementsSet().isEmpty();
		} catch (Exception e) {
			return false;
		}
	}

	/** Called after an element's changes are applied; {@code created} tells whether it was new before this apply or save. */
	@FunctionalInterface
	public interface ApplyCallback<T> {
		void applied(T element, ITreeManager tree, boolean created);
	}

	@Override
	public void applyChanges() {
		applyChanges(getPersistedEntity().isNew());
	}

	/** Says what is wrong with the formula of an element with the operation SCRIPT, if anything is: it would show 0 in every View. */
	protected boolean formulaRefused() {
		if (!(element instanceof DynamicElement de) || !de.isScriptType()) {
			return false;
		}
		updateFromProvider(false); // the selected elements, as the panel has them
		String problem = de.formulaProblem();
		if (problem != null) {
			warn("Not applied: " + problem + ".");
		}
		return problem != null;
	}

	/**
	 * {@code created}: the element was new before; saveChanges() knows it before checkManaged() gives it an id. Whether the
	 * changes were applied.
	 */
	private boolean applyChanges(boolean created) {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		if (isValid()) {
			updateFromProvider(false);
			if (element instanceof DynamicElement de && de.getDimension() != null) {
				String ranking = DynamicElementCalculator.namedRanking(de, de.getDimension().getDynamicElements());
				if (ranking != null) {
					warn("The Ranking " + ranking + " cannot be part of a " + de.getType().getLabel()
							+ ": its members are calculated per View. Use the Ranking's Rest instead.");
					return false;
				}
			}
			if (formulaRefused()) {
				return false;
			}
			applyShadowCopy();
			invalidateLocalCache(element);
			refresh(false);
			if (applyCallback != null) {
				applyCallback.applied(getPersistedEntity(), getDynamicTree(), created);
			}
			return true;
		} else {
			warn("Element not valid!");
			return false;
		}
	}

	@Override
	public void revertChanges() {
		closeDialog();
	}

	@Override
	public T getPersistedEntity() {
		return getInstance();
	}

	@Override
	public void saveChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		if (isValid()) {
			if (formulaRefused()) {
				return; // before a new element is stored
			}
			EntityManager em = getEntityManager();
			boolean created = getPersistedEntity().isNew();
			setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
			if (!applyChanges(created)) {
				return; // the reason is shown
			}
			setInstance(saveEntity(em, getPersistedEntity())); // saveEntity reports "… saved"
			PrimeFaces.current().ajax().update("dimensionPanel");
		}
	}

	public Map<IDynamicAccess, CompletableFuture<ITreeManager>> getLocalDynCache() {
		return localDynData;
	}

	protected DynamicDimension getDynamicDimension() {
		return dim;
	}

	public ApplyCallback<T> getApplyCallback() {
		return applyCallback;
	}

	public void setApplyCallback(ApplyCallback<T> applyCallback) {
		this.applyCallback = applyCallback;
	}

	@Override
	protected void instanceSelected() {
		super.instanceSelected();
		this.setElement(getShadowCopy());
		try {
			initEditor(dim);
		} catch (ComponentRuntimeException re) {
			error("Failed to initialize editor", re);
			log.warn("DynamicAccessUI.instanceSelected failed: " + Errors.describe(re), re);
		}
	}

	@Override
	public boolean isManaged() {
		return super.isManaged() && getEntity() != null;
	}

	public String getCloneName() {
		if (cloneName == null) {
			cloneName = getEntity().getName() + "-clone";
		}
		return cloneName;
	}

	public void setCloneName(String cloneName) {
		this.cloneName = cloneName;
	}

}
