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

package com.proclos.colibriweb.entity.etl;

import org.jdom2.Text;
import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

import com.proclos.colibriweb.ISelectionItem;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferable;
import com.proclos.colibriweb.entity.ImportException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;

@Entity
public class Variable extends BaseEntity implements ICopyable<Variable>, ISelectionItem, ITransferable {

	/**
	 * 
	 */
	private static final long serialVersionUID = 7712783544952859194L;

	private String name;
	@Column(columnDefinition = "TEXT")
	private String value;
	@Column(columnDefinition = "TEXT")
	private String comment;

	@Override
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String commment) {
		this.comment = commment;
	}

	@Override
	public Variable copyOf() {
		return copyOf(new Variable());
	}

	@Override
	public <S extends Variable> S copyOf(S copy) {
		copy.setActive(this.getActive());
		copy.setComment(this.getComment());
		copy.setName(this.getName());
		copy.setValue(this.getValue());
		return copy;
	}

	@Override
	public Element toXml() throws ExportException {
		try {
			Element v = new Element("variable");
			v.setAttribute("name", getName());
			Element comment = new Element("comment");
			Text cdata = XMLUtil.cdata(getComment());
			comment.addContent(cdata);
			v.addContent(comment);
			Element value = new Element("default");
			value.setText(getValue());
			v.addContent(value);
			return v;
		} catch (Exception e) {
			throw new ExportException(e.getMessage());
		}
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		try {
			setName(element.getAttributeValue("name"));
			setValue(element.getChildText("default"));
			setComment(element.getChildText("comment"));
		} catch (Exception e) {
			throw new ImportException(e.getMessage());
		}
	}

	@Override
	public String getLabel() {
		return getName();
	}

}
