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

package com.proclos.colibriweb.olap;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.ArrayUtils;

import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElementProxy;

public class ElementWrapper implements IElementProxy {

	public static final Byte FLAG_SELECTED = 1;

	private IElement element;
	private String[] parentpath = new String[0];
	private Long paloElementId;
	private Set<List<String>> blockPath = new HashSet<>();
	private IElementProxy substitueCalc;
	private Double weight;
	private Byte flag;

	public ElementWrapper() {
	}

	public ElementWrapper(IElement element, String[] parentpath) {
		this.element = element;
		this.parentpath = parentpath;
	}

	/** Copy, so a calculation can preprocess it (paloElementId, substitueCalc) without touching the original. */
	public ElementWrapper(ElementWrapper other) {
		this.element = other.element;
		this.parentpath = other.parentpath;
		this.paloElementId = other.paloElementId;
		this.blockPath = new HashSet<>(other.blockPath);
		this.substitueCalc = other.substitueCalc;
		this.weight = other.weight;
		this.flag = other.flag;
	}

	public IElement getElement() {
		return element;
	}

	public void setElement(IElement element) {
		this.element = element;
	}

	public String[] getPath() {
		return ArrayUtils.add(parentpath, element.getName());
	}

	public String getStringPath() {
		return PaloLibUtil.pathArrayToString(getPath());
	}

	public void setParentPath(String[] path) {
		this.parentpath = path;
	}

	public String[] getParentPath() {
		return parentpath;
	}

	public String getParentName() {
		if (parentpath.length > 0) {
			return parentpath[parentpath.length - 1];
		}
		return null;
	}

	public String getParentStringPath() {
		return PaloLibUtil.pathArrayToString(parentpath);
	}

	public Set<String> getAncestorPathes() {
		Set<String> result = new HashSet<>();
		for (int i = parentpath.length; i >= 1; i--) {
			String[] p = ArrayUtils.subarray(parentpath, 0, i);
			result.add(PaloLibUtil.pathArrayToString(p));
		}
		return result;
	}

	public String toString(IAttribute attribute) {
		return toString(attribute, true);
	}

	public String toString(IAttribute attribute, boolean fallbackToDefault) {
		if (getElement() == null) {
			return "";
		}
		if (attribute != null) {
			try {
				String value = attribute.evaluate(getElement(), fallbackToDefault).toString();
				// where the name stands in for a missing attribute value, the element's label does
				return value.equals(getElement().getName()) ? ElementLabel.of(getElement()) : value;
			} catch (Exception e) {
				// no attribute value: the fallback below
			}
		}
		return ElementLabel.of(getElement()); // fallback if attribute is null or error occurs on attribute evaluation
	}

	public Long getId() {
		return element.getId();
	}

	public boolean isArteficial() {
		return element != null ? element.getType().isDynamic() : false;
	}

	public Long getPaloElementId() {
		return paloElementId;
	}

	public void setPaloElementId(Long paloElementId) {
		this.paloElementId = paloElementId;
	}

	public Set<List<String>> getBlockPath() {
		return blockPath;
	}

	public boolean isArteficialCalc() {
		return getCalcElement().getType().isDynamic();
	}

	public void setSubstitueCalc(IElementProxy substitueCalc) {
		this.substitueCalc = substitueCalc;
	}

	public IElement getCalcElement() {
		return substitueCalc != null && substitueCalc.getElement() != null ? substitueCalc.getElement() : getElement();
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof ElementWrapper) || getElement() == null) {
			return false;
		}
		ElementWrapper other = (ElementWrapper) obj;
		if (other.getElement() == null) {
			return false;
		}
		return this.getElement().getName().equals(other.getElement().getName()) && Arrays.equals(this.parentpath, other.parentpath);
	}

	@Override
	public int hashCode() {
		return getElement() != null ? getElement().getName().hashCode() : super.hashCode();
	}

	public boolean needsExpansion() {
		if (substitueCalc == null) {
			for (IElement c : getElement().getChildren()) {
				if (c.getType().isDynamic())
					return true;
			}
		}
		return false;
	}

	public Double getWeight() {
		return weight;
	}

	public void setWeight(Double weight) {
		this.weight = weight;
	}

	@Override
	public String toString() {
		return String.format("%s[id=%d]", getClass().getSimpleName(), getId());
	}

	public Byte getFlag() {
		return flag;
	}

	public void setFlag(Byte flag) {
		this.flag = flag;
	}

}
