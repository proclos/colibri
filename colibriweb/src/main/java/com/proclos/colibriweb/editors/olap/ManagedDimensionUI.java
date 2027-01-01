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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import com.proclos.colibriweb.editors.etl.IUIEntityEditor;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.olap.AttributeList;
import com.proclos.colibriweb.modules.olap.DynamicAccessList;
import com.proclos.colibriweb.modules.olap.DynamicElementList;
import com.proclos.colibriweb.olap.LazyOlapTreeModel;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.FilterProvider;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IDimension;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class ManagedDimensionUI extends EntityController<ManagedDimension> implements IUIEntityEditor<ManagedDimension> {

	private static final Logger log = LogManager.getLogger(ManagedDimensionUI.class);

	@Inject
	protected AttributeList attributeList;

	@Inject
	protected DynamicElementList dynamicElementList;

	@Inject
	protected DynamicAccessList dynamicAccessList;

	public final static String DIMENSION = "Native";
	public final static String ATTRIBUTES = "Attributes";
	public final static String DYNAMICS = "Dynamics";
	public final static String ACCESS = "Access";

	private ManagedDimension shadowCopy;
	private Runnable applyCallback = null;
	private String activeArea = DIMENSION;

	private Consumer<ManagedAttribute> attributeCallback;
	private Consumer<DynamicElement> elementCallback;
	private Consumer<DimensionAccess> accessCallback;

	private LazyOlapTreeModel treeModel;

	@Override
	public void clear() {
		super.clear();
		shadowCopy = null;
		activeArea = DIMENSION;
		attributeList.clearAll();
		dynamicElementList.clearAll();
		dynamicAccessList.clearAll();
		treeModel = null;
	}

	@PostConstruct
	public void init() {
		ModuleConfig daConfig = new ModuleConfig();
		daConfig.setName("dynamicAccess");
		daConfig.setLabel("Access Restriction");
		daConfig.setScope(userSession.getCurrentScope());
		daConfig.getFilters().add(FilterProvider.getActiveFilter());
		dynamicAccessList.initialize(daConfig);
		ModuleConfig attributeConfig = new ModuleConfig();
		attributeConfig.setName("managedAttributes");
		attributeConfig.setLabel("Attributes");
		attributeConfig.setScope(userSession.getCurrentScope());
		attributeConfig.getFilters().add(FilterProvider.getActiveFilter());
		attributeList.initialize(attributeConfig);
		ModuleConfig deConfig = new ModuleConfig();
		deConfig.setName("dynamicElements");
		deConfig.setLabel("Dynamic Elements");
		deConfig.setScope(userSession.getCurrentScope());
		deConfig.getFilters().add(FilterProvider.getActiveFilter());
		dynamicElementList.initialize(deConfig);
	}

	protected void initDynamicAccessList() {
		TransferableContext context = new TransferableContext();
		context.setProject(getPersistedEntity().getProject());
		context.setConnection(getPersistedEntity().getConnection());
		context.setDimension(getPersistedEntity());
		dynamicAccessList.setContext(context);
		dynamicAccessList.setSelectCallback(accessCallback);
		dynamicAccessList.setDeleteCallback((DimensionAccess da) -> {
			if (getPersistedEntity().getDimensionAccess().contains(da)) {
				getEntity().getDimensionAccess().remove(da);
			}
		});
	}

	protected void initAttributeList() {
		TransferableContext context = new TransferableContext();
		context.setProject(getPersistedEntity().getProject());
		context.setConnection(getPersistedEntity().getConnection());
		context.setDimension(getPersistedEntity());
		attributeList.setContext(context);
		attributeList.setSelectCallback(attributeCallback);
		attributeList.setDeleteCallback((ManagedAttribute a) -> {
			if (getPersistedEntity().getSyntheticAttributes().contains(a)) {
				getPersistedEntity().getSyntheticAttributes().remove(a);
			}
		});
	}

	protected void initDynamicElementList() {
		TransferableContext context = new TransferableContext();
		context.setProject(getPersistedEntity().getProject());
		context.setConnection(getPersistedEntity().getConnection());
		context.setDimension(getPersistedEntity());
		dynamicElementList.setContext(context);
		dynamicElementList.setSelectCallback(elementCallback);
		dynamicElementList.setDeleteCallback((DynamicElement e) -> {
			if (getPersistedEntity().getDynamicElements().contains(e)) {
				getPersistedEntity().getDynamicElements().remove(e);
			}
		});
	}

	public void initEditor() {
		this.shadowCopy = getPersistedEntity().shallowCopyOf(new ManagedDimension());
		initDynamicAccessList();
		initAttributeList();
		initDynamicElementList();
	}

	public void setAccessCallback(Consumer<DimensionAccess> accessCallback) {
		this.accessCallback = accessCallback;
	}

	public void setElementCallback(Consumer<DynamicElement> elementCallback) {
		this.elementCallback = elementCallback;
	}

	public void setAttributeCallback(Consumer<ManagedAttribute> attributeCallback) {
		this.attributeCallback = attributeCallback;
	}

	public void setDynamicAccessList(DynamicAccessList dynamicAccessList) {
		this.dynamicAccessList = dynamicAccessList;
	}

	public DynamicAccessList getDynamicAccessList() {
		return dynamicAccessList;
	}

	public DynamicElementList getDynamicElementList() {
		return dynamicElementList;
	}

	public AttributeList getAttributeList() {
		return attributeList;
	}

	public String getActiveArea() {
		return activeArea;
	}

	public void setActiveArea(String activeArea) {
		this.activeArea = activeArea;
	}

	@Override
	public ManagedDimension getEntity() {
		return shadowCopy;
	}

	public List<String> getAreas() {
		return Arrays.asList(DIMENSION, DYNAMICS, ATTRIBUTES, ACCESS);
	}

	@Override
	public void applyChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		shadowCopy.shallowCopyOf(getPersistedEntity());
		if (applyCallback != null) {
			applyCallback.run();
		}
	}

	@Override
	public void saveChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager em = getEntityManager();
		setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
		shadowCopy.shallowCopyOf(getPersistedEntity()); // not applyChanges(): it marks the project as having unsaved changes
	}

	@Override
	public void revertChanges() {
	}

	@Override
	public ManagedDimension getPersistedEntity() {
		return getInstance();
	}

	public Runnable getApplyCallback() {
		return applyCallback;
	}

	public void setApplyCallback(Runnable applyCallback) {
		this.applyCallback = applyCallback;
	}

	@Override
	public Class<ManagedDimension> getEntityClass() {
		return ManagedDimension.class;
	}

	@Override
	protected void instanceSelected() {
		initEditor();
	}

	public LazyOlapTreeModel getTreeModel() {
		if (treeModel == null && isManaged()) {
			try {
				IDimension d = getInstance().getRestrictedDimension(getInstance().getOlapDimension(), getCurrentUser(), new AtomicLong(0l));
				if (d != null) {
					treeModel = new LazyOlapTreeModel(d);
				} else {
					treeModel = new LazyOlapTreeModel(new TreeManager(getEntity().getName()));
				}
			} catch (Exception e) {
				error("Failed to initialize LazyOlapTreeModel", e);
			}
		}
		return treeModel;
	}

	@Override
	public boolean isManaged() {
		return super.isManaged() && getEntity() != null;
	}

	@Override
	@Transactional
	public String persist() {
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		saveChanges();
		return super.persist();
	}

}
