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

package com.proclos.colibriweb.entity.olap;

import java.util.Arrays;

import org.apache.commons.lang3.StringUtils;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;

import com.proclos.colibriweb.olap.DynamicElementChanges;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "elementaccess_element_id_idx", columnList = "element_id") }) // foreign keys: deletes and lookups without a full scan
@EntityListeners(DynamicElementChanges.class) // cross-session cache invalidation
public class ElementAccess extends BaseEntity implements ICopyable<ElementAccess>, ITransferableEntity {

	public enum Operator {
		equal, contains, like, inRange, inLevelRange, isEmpty;

		public String getLabel() {
			switch (this) {
				case equal:
					return "=";
				case contains:
					return "∋";
				case like:
					return "*=";
				case inRange:
					return "<=>";
				default:
					return "";
			}
		}
	}

	public enum Mode {
		rootToBases, rootToNodes, rootToConsolidates, nodesToBases, onlyBases, onlyNodes, onlyRoots;

		public String getLabel() {
			switch (this) {
				case rootToBases:
					return "rootToLeaves";
				case nodesToBases:
					return "nodesToLeaves";
				case onlyBases:
					return "onlyLeaves";
				default:
					return this.toString();
			}
		}
	}

	/**
	 * What a rule does with the elements selected so far: accept adds what it finds, deny removes it, restrict keeps
	 * only it. The names are the stored values and the filter's condition types.
	 */
	public enum Logic {
		accept, deny, restrict;

		/** The name shown to users. */
		public String getLabel() {
			return this == restrict ? "keep only" : name();
		}
	}

	/**
	 * 
	 */
	private static final long serialVersionUID = 6295511042922926948L;
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(nullable = true)
	private DynamicElement element;
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(nullable = true)
	private DimensionAccess dimension;
	@Enumerated(EnumType.STRING)
	private Logic accept = Logic.accept;
	@Enumerated(EnumType.STRING)
	private Operator operator = Operator.equal;
	@Enumerated(EnumType.STRING)
	private Mode mode = Mode.rootToBases;
	@Column(length = 3000)
	private String value;
	private Integer sortOrder;
	/**
	 * The block of rules this rule belongs to, counted from 0; null (every rule stored before blocks existed) is
	 * block 0. The rules of a block apply in sortOrder; the results of the blocks are united.
	 */
	private Integer block;
	private String attribute;
	private Boolean ignoreCase;
	private Double weight;

	public DimensionAccess getDimension() {
		return dimension;
	}

	public void setDimension(DimensionAccess dimension) {
		this.dimension = dimension;
	}

	public Logic getAccept() {
		return accept;
	}

	public void setAccept(Logic accept) {
		this.accept = accept;
	}

	public Operator getOperator() {
		return operator;
	}

	public void setOperator(Operator operator) {
		this.operator = operator;
	}

	public Mode getMode() {
		return mode;
	}

	public void setMode(Mode mode) {
		this.mode = mode;
	}

	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
	}

	public Logic[] getAvailableLogic() {
		return Logic.values();
	}

	public Mode[] getAvailableModes() {
		return Mode.values();
	}

	public Operator[] getAvailableOperators() {
		return Operator.values();
	}

	public Integer getSortOrder() {
		return sortOrder;
	}

	public int getBlock() {
		return block != null ? block : 0;
	}

	public void setBlock(Integer block) {
		this.block = block;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	public DynamicElement getElement() {
		return element;
	}

	public void setElement(DynamicElement element) {
		this.element = element;
	}

	public String getAttribute() {
		return attribute;
	}

	public void setAttribute(String attribute) {
		this.attribute = attribute;
	}

	@Override
	public ElementAccess copyOf() {
		return copyOf(new ElementAccess());
	}

	@Override
	public <S extends ElementAccess> S copyOf(S copy) {
		copy.setAccept(this.getAccept());
		copy.setActive(this.getActive());
		copy.setAttribute(this.getAttribute());
		copy.setDimension(this.getDimension());
		copy.setElement(this.getElement());
		copy.setMode(this.getMode());
		copy.setOperator(this.getOperator());
		copy.setSortOrder(this.getSortOrder());
		copy.setBlock(this.block);
		copy.setValue(this.getValue());
		copy.setIgnoreCase(ignoreCase);
		copy.setWeight(this.getWeight());
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		Element op = new Element(getAccept().toString());
		String value = getValue();
		if ("*".equals(value) && Operator.like.equals(getOperator())) { // fix for regexp
			value = ".";
		}
		op.setAttribute("id", String.valueOf(getId() != null ? getId() : -1));
		op.setAttribute("mode", getMode().toString());
		op.setAttribute("value", value == null ? "" : value);
		op.setAttribute("operator", getOperator().toString());
		setXMLAttribute(op, "weight", String.valueOf(getWeight()));
		if (!StringUtils.isAllBlank(getAttribute())) {
			op.setAttribute("attribute", getAttribute());
		}
		if (ignoreCase != null) {
			op.setAttribute("ignoreCase", String.valueOf(ignoreCase));
		}
		if (Boolean.FALSE.equals(getActive())) {
			op.setAttribute("active", "false"); // only a switched off condition is marked
		}
		if (getBlock() != 0) {
			op.setAttribute("block", String.valueOf(getBlock()));
		}
		return op;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			setAccept(Logic.valueOf(element.getName()));
			setActive(!"false".equals(element.getAttributeValue("active")));
			setMode(Mode.valueOf(element.getAttributeValue("mode")));
			setValue(element.getAttributeValue("value"));
			setOperator(Operator.valueOf(element.getAttributeValue("operator")));
			setAttribute(element.getAttributeValue("attribute"));
			setIgnoreCase(Boolean.parseBoolean(element.getAttributeValue("ignoreCase", String.valueOf(!Operator.like.equals(getOperator())))));
			if (element.getAttribute("weight") != null) {
				setWeight(Double.valueOf(element.getAttributeValue("weight")));
			}
			setBlock(element.getAttribute("block") != null ? Integer.valueOf(element.getAttributeValue("block")) : null);

		} catch (Exception e) {
			throw new ImportException(e.getMessage());
		}
	}

	public String getName() {
		return String.valueOf(getId());
	}

	public Boolean getIgnoreCase() {
		// backwards compatibility if not set
		if (ignoreCase == null && operator != null) {
			switch (operator) {
				case like:
					return false;
				default:
					return true;
			}
		}
		return ignoreCase;
	}

	public void setIgnoreCase(Boolean ignoreCase) {
		this.ignoreCase = ignoreCase;
	}

	public Double getWeight() {
		return weight;
	}

	public void setWeight(Double weight) {
		this.weight = weight;
	}

	public boolean isValid() {
		return Boolean.TRUE.equals(getActive())
				&& (!StringUtils.isAllEmpty(getValue()) || Arrays.asList(Operator.like, Operator.isEmpty).contains(getOperator()));
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		throw new UnsupportedOperationException("Unimplemented method 'applyImportContext'");
	}

	@Override
	public void setName(String name) {
		// Nothing
	}

	@Override
	public String getLabel() {
		return getName();
	}

}
