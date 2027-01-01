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

package com.proclos.etl.core.persistence;

import com.proclos.etl.core.util.Errors;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.XMLUtil;

public class DistributedDrillthroughDescriptor {

	private String sourceIdAttribute = "ID";
	private String shardingDimension = "System";

	public void fromXMLString(String xml) throws ComponentRuntimeException {
		try {
			Element element = XMLUtil.stringTojdom(xml);
			setSourceIdAttribute(element.getAttributeValue("sourceid", getSourceIdAttribute()));
			setShardingDimension(element.getAttributeValue("sharding", getShardingDimension()));
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to read distributed drillthrough descriptor: " + Errors.describe(e), e);
		}
	}

	public String toXMLString() throws ComponentRuntimeException {
		Element root = new Element("Descriptor");
		root.setAttribute("sourceid", getSourceIdAttribute());
		root.setAttribute("sharding", getShardingDimension());
		try {
			return XMLUtil.jdomToString(root);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to write distributed drillthrough descriptor: " + Errors.describe(e), e);
		}
	}

	public String getSourceIdAttribute() {
		return sourceIdAttribute;
	}

	public void setSourceIdAttribute(String sourceIdAttribute) {
		if (sourceIdAttribute != null) {
			this.sourceIdAttribute = sourceIdAttribute;
		}
	}

	public String getShardingDimension() {
		return shardingDimension;
	}

	public void setShardingDimension(String shardingDimension) {
		if (shardingDimension != null) {
			this.shardingDimension = shardingDimension;
		}
	}

}
