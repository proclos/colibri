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

package com.proclos.colibriweb.modules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.proclos.colibriweb.entity.DisplayDescriptor;

public class TableUtil {

	// --- available Columns ----------------------------------------
	private List<DisplayDescriptor> descriptors = new ArrayList<>();
	private List<DisplayDescriptor> availableDescriptors;

	private List<DisplayDescriptor> leftDescriptors = new ArrayList<>();
	private List<DisplayDescriptor> leftVisibleDescriptors = null;
	private List<DisplayDescriptor> rightDescriptors = new ArrayList<>();
	private List<DisplayDescriptor> rightVisibleDescriptors = null;
	private Map<String, DisplayDescriptor> descriptorMap = new HashMap<>();

	private List<DisplayDescriptor> centerDescriptors = new ArrayList<>();
	private List<DisplayDescriptor> centerVisibleDescriptors = new ArrayList<>();

	// -------------------------------------------------------------
	// begin - constructors
	// -------------------------------------------------------------

	// --- plain Constructor ----------------------------------------
	public TableUtil() {
	}

	// --- init Constructor -----------------------------------------
	public TableUtil(List<DisplayDescriptor> availableDescriptors) {
		// --- init descriptors ------------------
		this.availableDescriptors = availableDescriptors;

		restoreDefaults();
	}

	public void restoreDefaults() {
		descriptors = new ArrayList<>();
		leftDescriptors.clear();
		centerDescriptors.clear();
		rightDescriptors.clear();
		descriptorMap.clear();
		for (DisplayDescriptor dd : availableDescriptors) {
			DisplayDescriptor d = dd.copyOf();
			descriptors.add(d);
			descriptorMap.put("col-" + d.getCleanDisplayName(), d);
			if ("left".equals(d.getArea())) {
				leftDescriptors.add(d);
			} else if ("right".equals(d.getArea())) {
				rightDescriptors.add(d);
			} else {
				centerDescriptors.add(d);
			}
		}
		if (rightDescriptors.isEmpty() && !leftDescriptors.isEmpty()) {
			DisplayDescriptor tmp = leftDescriptors.get(leftDescriptors.size() - 1);
			leftDescriptors.remove(tmp);
			rightDescriptors.add(tmp);
		}
		leftVisibleDescriptors = null;
		centerVisibleDescriptors = null;
		rightVisibleDescriptors = null;
	}

	// -------------------------------------------------------------
	// end - constructors
	// -------------------------------------------------------------
	public List<DisplayDescriptor> getDescriptors() {
		return descriptors;
	}

	public void setDescriptors(List<DisplayDescriptor> descriptors) {
		this.descriptors = descriptors;
	}

	public List<DisplayDescriptor> getLeftDescriptors() {
		return leftDescriptors;
	}

	public void setLeftDescriptors(List<DisplayDescriptor> leftDescriptors) {
		this.leftDescriptors = leftDescriptors;
	}

	public List<DisplayDescriptor> getCenterDescriptors() {
		return centerDescriptors;
	}

	public void setCenterDescriptors(List<DisplayDescriptor> centerDescriptors) {
		this.centerDescriptors = centerDescriptors;
	}

	public List<DisplayDescriptor> getRightDescriptors() {
		return rightDescriptors;
	}

	public void setRightDescriptors(List<DisplayDescriptor> rightDescriptors) {
		this.rightDescriptors = rightDescriptors;
	}

	public Boolean isEmpty(String area) {
		if ("left".equals(area)) {
			if (leftDescriptors.size() > 0)
				return false;
		}
		if ("right".equals(area)) {
			if (rightDescriptors.size() > 0)
				return false;
		}
		return true;
	}

	public List<DisplayDescriptor> getLeftVisibleDescriptors() {
		if (leftVisibleDescriptors == null) {
			leftVisibleDescriptors = new ArrayList<>();
			for (DisplayDescriptor dd : leftDescriptors) {
				if (dd.isVisible())
					leftVisibleDescriptors.add(dd);
			}
		}
		return leftVisibleDescriptors;
	}

	public void setLeftVisibleDescriptors(List<DisplayDescriptor> leftVisibleDescriptors) {
		this.leftVisibleDescriptors = leftVisibleDescriptors;
	}

	public List<DisplayDescriptor> getCenterVisibleDescriptors() {
		if (centerVisibleDescriptors == null) {
			centerVisibleDescriptors = new ArrayList<>();
			for (DisplayDescriptor dd : centerDescriptors) {
				if (dd.isVisible())
					centerVisibleDescriptors.add(dd);
			}
		}
		return centerVisibleDescriptors;
	}

	public void setCenterVisibleDescriptors(List<DisplayDescriptor> centerVisibleDescriptors) {
		this.centerVisibleDescriptors = centerVisibleDescriptors;
	}

	public List<DisplayDescriptor> getRightVisibleDescriptors() {
		if (rightVisibleDescriptors == null) {
			rightVisibleDescriptors = new ArrayList<>();
			for (DisplayDescriptor dd : rightDescriptors) {
				if (dd.isVisible())
					rightVisibleDescriptors.add(dd);
			}
		}
		return rightVisibleDescriptors;
	}

	public void setRightVisibleDescriptors(List<DisplayDescriptor> rightVisibleDescriptors) {
		this.rightVisibleDescriptors = rightVisibleDescriptors;
	}

}
