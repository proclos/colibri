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

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.createError;

import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.colibriweb.tags.ITaggable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.jdom2.Verifier;
import org.primefaces.PrimeFaces;
import org.primefaces.event.ReorderEvent;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.editors.etl.EditComponent;
import com.proclos.colibriweb.editors.etl.IEntityEditor;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.olap.LazyOlapTreeModel;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.colibriweb.system.Security;
import com.proclos.joc.IDimension;

import io.quarkus.logging.Log;
import jakarta.enterprise.context.Dependent;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.AbortProcessingException;
import jakarta.faces.event.AjaxBehaviorEvent;
import jakarta.faces.validator.ValidatorException;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Dependent
public class ManagedAttributeUI extends EntityController<ManagedAttribute> implements IEntityEditor<ManagedAttribute> {

	private ManagedAttribute shadowEntity;

	private SyntheticAttribute result = null;

	private List<AttributePiece> attributeList = null;
	private List<String> availableAttributes = null;

	private Consumer<ManagedAttribute> applyCallback = null;
	private EditComponent<AttributePiece> attributeEdit;
	private LazyOlapTreeModel treeModel;

	private PanelHelper panel = null;
	private String cloneName = null;

	@Override
	public void clear() {
		super.clear();
		shadowEntity = null;
		result = null;
		attributeList = null;
		availableAttributes = null;
		attributeEdit = null;
		treeModel = null;
		cloneName = null;
	}

	public PanelHelper getPanel() {
		return panel;
	}

	public void setPanel(PanelHelper panel) {
		this.panel = panel;
	}

	public EditComponent<AttributePiece> getAttributeEdit() {
		if (attributeEdit == null) {
			attributeEdit = new EditComponent<>(new ArrayList<AttributePiece>(shadowEntity.getValueList()), AttributePiece.class, 1, 99) {
				protected AttributePiece createNewItem() {
					AttributePiece newItem = super.createNewItem();
					newItem.setId(items.size());
					List<String> attributes = new ArrayList<>(getInstance().getDimension().getAttributes());
					attributes.add(0, null);
					List<String> usedAttributes = items.stream().map(ts -> ts.getValue()).collect(Collectors.toList());
					attributes.removeAll(usedAttributes);
					if (attributes.size() > 0) {
						newItem.setValue(attributes.get(0));
					}
					newItem.setAttributeSelector(
							new SelectOneMenuListSelector<String>(newItem.getValue(), new ArrayList<>(getInstance().getDimension().getAttributes())));
					return newItem;
				}

				@Override
				protected void listChanged() {
					updatePreview();
				}
			};
		}
		return attributeEdit;
	}

	public void onRowReorder(ReorderEvent event) {
		updatePreview();
	}

	public void setAttributeEdit(EditComponent<AttributePiece> attributeEdit) {
		this.attributeEdit = attributeEdit;
	}

	// ---------------------------------------------------------------------
	private String generateName() {
		String newName = "";
		for (AttributePiece ts : getAttributeList()) {
			if (ts.getLabel() != null) {
				newName += ts.getLabel();
			} else if (!StringUtils.isAllBlank(ts.getValue())) {
				newName += ts.getValue();
			} else {
				newName += "Element";
			}
			newName += "-";
		}
		newName += getEntity().getMultiColumn() ? "M" : "D";
		return newName;
	}

	public List<String> getAvailableAttributes() {
		if (availableAttributes == null) {
			availableAttributes = new ArrayList<String>();
			availableAttributes.add(null);
			availableAttributes.addAll(shadowEntity.getDimension().getAttributes());
		}
		return availableAttributes;
	}

	public void setAvailableAttributes(List<String> availableAttributes) {
		this.availableAttributes = availableAttributes;
	}

	public List<AttributePiece> getAttributeList() {
		return attributeList;
	}

	public void setAttributeList(List<AttributePiece> attributeList) {
		this.attributeList = attributeList;
	}

	@Override
	protected ITaggable taggable() {
		return getEntity() instanceof ITaggable t ? t : null;
	}

	@Override
	public ManagedAttribute getEntity() {
		return shadowEntity;
	}

	protected String getOrigName() {
		return getPersistedEntity().getName();
	}

	protected void checkName() {
		String origName = getOrigName();
		if (origName == null) {
			getEntity().setName(generateName());
			PrimeFaces.current().ajax().update("attributePanel:nameField");
		}
	}

	protected void initTreeModel() {
		Log.info("starting init");
		setAttributeList(new ArrayList<>(getAttributeEdit().getItems()));
		if (treeModel == null && isManaged()) {
			try {
				IDimension d = getInstance().getDimension().getRestrictedDimension(getInstance().getDimension().getOlapDimension(), getCurrentUser(), new AtomicLong(0l));
				treeModel = new LazyOlapTreeModel(d);
			} catch (Exception e) {
				error("Failed to initialize ETLDataUtil", e);
			}
		}
		if (treeModel != null) {
			if (result == null) {
				result = new SyntheticAttribute(getPersistedEntity().getId(), getEntity().getName(), getAttributeList(), treeModel.getDimension(),
						Boolean.TRUE.equals(shadowEntity.getMultiColumn()), shadowEntity.getDelimiter());
			}
			result.setDelimter(shadowEntity.getDelimiter());
			result.setMultiColumn(shadowEntity.getMultiColumn());
			result.setValueList(getAttributeList());
			treeModel.setAttribute(result);
			treeModel.updateAttribute(); // force reinit
			treeModel.getPreviewTree();
			treeModel.getDatasource();
		}
	}

	public void updatePreview() {
		initTreeModel();
		checkName();
		invalidDateFormatsShown();
		PrimeFaces.current().ajax().update("attributePanel:previewContainer");
	}

	/** Tells the user about the pieces' date formats that are not date patterns; true if there are any. */
	private boolean invalidDateFormatsShown() {
		List<String> invalid = SyntheticAttribute.invalidDateFormats(getAttributeList());
		if (!invalid.isEmpty()) {
			addGlobalError("Not a date format: " + String.join(", ", invalid));
		}
		return !invalid.isEmpty();
	}

	@Override
	public void applyChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.EDIT);
		updatePreview();
		if (!SyntheticAttribute.invalidDateFormats(getAttributeList()).isEmpty()) {
			return; // updatePreview told the user
		}
		// --- update Attributes ---------------------------
		shadowEntity.getValueList().clear();
		shadowEntity.getValueList().addAll(getAttributeList());

		// --- recalculate AttributeXML --------------------
		shadowEntity.calculateAttributeXml();

		// --- copy shadowed values back -------------------
		shadowEntity.shallowCopyOf(getPersistedEntity());
		if (applyCallback != null) {
			applyCallback.accept(getPersistedEntity());
		}
	}

	@Override
	public void revertChanges() {

		// --- reset attributeList -------------------------
		// attributeList = null;

		// --- make a fresh copy ---------------------------
		// persistedEntity.copyOf(shadowEntity);

	}

	public void toggleMultiColumn() {
		shadowEntity.setMultiColumn(!shadowEntity.getMultiColumn());
		updatePreview();
	}

	public void onDelimiterChanged(AjaxBehaviorEvent _event) {
		updatePreview();
	}

	public SyntheticAttribute getResult() {
		return result;
	}

	public void setResult(SyntheticAttribute result) {
		this.result = result;
	}

	@Override
	public void saveChanges() {
		Security.instance().checkRestriction(getPersistedEntity(), Security.MANAGE);
		EntityManager em = ManagedAttribute.getEntityManager();
		setInstance(HibernateUtil.checkManaged(em, getPersistedEntity()));
		applyChanges();
		PrimeFaces.current().ajax().update("dimensionPanel");
	}

	@Override
	public ManagedAttribute getPersistedEntity() {
		return getInstance();
	}

	public Consumer<ManagedAttribute> getApplyCallback() {
		return applyCallback;
	}

	public void setApplyCallback(Consumer<ManagedAttribute> applyCallback) {
		this.applyCallback = applyCallback;
	}

	@Override
	public Class<ManagedAttribute> getEntityClass() {
		return ManagedAttribute.class;
	}

	@Override
	public void setNewInstanceProperties() {
		super.setNewInstanceProperties();
	}

	@Override
	protected void instanceSelected() {
		super.instanceSelected();
		this.shadowEntity = getPersistedEntity().shallowCopyOf(new ManagedAttribute());
		result = null;
		initTreeModel();
		checkName();
	}

	public boolean isTreeModelInitialized() {
		return treeModel != null;
	}

	public LazyOlapTreeModel getTreeModel() {
		return treeModel;
	}

	public List<String> completeDateFormat(String query) {
		List<String> list = LocaleUtil.getInstance().getCommonDateFormatPatterns();
		return list.stream().filter(t -> t.startsWith(query)).collect(Collectors.toList());
	}

	@Override
	@Transactional
	public String persist() {
		setAttributeList(new ArrayList<>(getAttributeEdit().getItems()));
		if (invalidDateFormatsShown()) {
			throw new AbortProcessingException("not a date format"); // the panel stays open: its close action is skipped
		}
		if (!unchangedElsewhere()) {
			return null; // stay, with the message
		}
		saveChanges();
		return super.persist();
	}

	@Override
	public boolean isManaged() {
		return super.isManaged() && getEntity() != null;
	}

	@Override
	public void close() {
		getPanel().setPanelExpanded(false);
	}

	protected void validateAttribute(FacesContext context, UIComponent component, Object obj, String current) throws ValidatorException {
		// syntactic check
		String name = (String) obj;
		if (name != null) {
			name = name.toLowerCase().trim();
			final String reason = Verifier.checkCharacterData(name);
			if (reason != null) {
				throw new ValidatorException(createError(reason));
			}
		} else {
			throw new ValidatorException(createError("Name must not be empty"));
		}
		// persistent check
		Long dimId = getEntity().getDimension().getId();
		// a clone (current null) may not keep its source's name; an attribute not saved yet has no id to leave out
		Long ownId = current != null ? getPersistedEntity().getId() : null;
		String query = "from ManagedAttribute att where " + (ownId != null ? "att.id != " + ownId + " and " : "") + "att.dimension.id = " + dimId + " and ";
		ValidationUtil.requireUnique(query + "att.name is not null and lower(att.name) = :value", name, current != null ? getPersistedEntity().getName() : null,
				"Attribute with this name already exists for this dimension");
	}

	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateAttribute(context, component, obj, getEntity().getName());
	}

	public void validateClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateAttribute(context, component, obj, null);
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
