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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import com.proclos.colibriweb.tags.ITaggable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

import org.jdom2.Element;
import org.jdom2.output.Format;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.Transient;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "managedattribute_dimension_id_idx", columnList = "dimension_id") }) // foreign keys: deletes and lookups without a full scan
public class ManagedAttribute extends BaseEntity implements ICopyable<ManagedAttribute>, ITransferableEntity, Comparable<ManagedAttribute>, ITaggable {

	private static final Logger log = LogManager.getLogger(ManagedAttribute.class);

	private static final long serialVersionUID = 6514442211203349301L;

	// --- Namespace -------------------
	private String name;
	/** The tag ({@link ITaggable}, one at most), in the column of the former label. */
	@Column(name = "label")
	private String tags;
	@Column(length = 32768)
	private String description;

	// --- for sorting purpose ---------
	private Integer sortOrder;

	// --- Attribute Template ----------
	private String template;
	@Column(length = 32768)
	private String xml;
	private Boolean multiColumn = true;
	private String delimiter;

	// --- parent Dimension ------------
	@ManyToOne(fetch = FetchType.LAZY)
	private ManagedDimension dimension;

	@Transient
	private String origName;

	public ManagedAttribute() {
	}

	public ManagedAttribute(ManagedDimension dim) {
		dimension = dim;
	}

	// --- Transient work variable -----
	@Transient
	private List<AttributePiece> valueList = null;

	// -----------------------------------------------------
	// begin - Entity Getter and Setters
	// -----------------------------------------------------
	@Override
	@UIDisplay(pos = 2, area = "left", width = "40%", searchable = true, display = "Synthetic Attribute")
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	@Override
	public String getLabel() {
		return getName();
	}

	@UIDisplay(pos = 99, area = "right", width = "40%", searchable = true, visible = false)
	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public Integer getSortOrder() {
		return sortOrder;
	}

	public void setSortOrder(Integer sortOrder) {
		this.sortOrder = sortOrder;
	}

	public String getTemplate() {
		return template;
	}

	public void setTemplate(String template) {
		this.template = template;
	}

	public ManagedDimension getDimension() {
		return dimension;
	}

	public void setDimension(ManagedDimension dimension) {
		this.dimension = dimension;
	}
	// -----------------------------------------------------
	// end - Entity Getter and Setters
	// -----------------------------------------------------

	// -----------------------------------------------------
	// begin - ICopyable Methods
	// -----------------------------------------------------
	@Override
	public Element toXml() throws ExportException {
		Element ele = new Element("syntheticAttribute");
		ele.setAttribute("name", getName());
		if (Boolean.FALSE.equals(getActive())) {
			ele.setAttribute("active", "false"); // only a switched off one is marked
		}
		if (getMultiColumn() != null) {
			ele.setAttribute("multiColumn", String.valueOf(getMultiColumn()));
		}
		if (getTags() != null) { // the tag, under the name the attribute had as the attribute's label
			ele.setAttribute("label", getTags());
		}
		if (getDescription() != null) {
			Element description = new Element("description");
			ele.addContent(description);
			description.addContent(XMLUtil.cdata(getDescription()));
		}
		if (getDelimiter() != null) {
			ele.setAttribute("delimiter", getDelimiter());
		}
		Element template = new Element("template");
		ele.addContent(template);
		template.addContent(XMLUtil.cdata(getTemplate()));

		ele.addContent(buildAttributeXml()); // an export must not change the entity
		return ele;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		setName(element.getAttributeValue("name"));
		setActive(!"false".equals(element.getAttributeValue("active")));
		setTags(element.getAttributeValue("label"));
		setDescription(element.getChildText("description"));
		setTemplate(element.getChildText("template"));
		setMultiColumn(Boolean.parseBoolean(element.getAttributeValue("multiColumn")));
		Element content = element.getChild("content");
		// an export from before 2026-10 may hold literal text pieces
		setDelimiter(dropTextPieces(content, getMultiColumn(), element.getAttributeValue("delimiter")));
		try {
			setXml(XMLUtil.jdomToString(content));
		} catch (Exception e) {
			log.warn("ManagedAttribute.fromXml failed: " + Errors.describe(e), e);
			throw new ImportException(e.getMessage());
		}
	}

	@Override
	public ManagedAttribute copyOf() {
		return copyOf(new ManagedAttribute());
	}

	@Override
	public <S extends ManagedAttribute> S copyOf(S copy) {
		copy.setName(getName());
		copy.setDescription(getDescription());
		copy.setTags(getTags());
		copy.setXml(getXml());
		copy.setTemplate(getTemplate());
		copy.setDimension(getDimension());
		copy.setActive(getActive());
		copy.setSortOrder(getSortOrder());
		copy.setMultiColumn(getMultiColumn());
		copy.setDelimiter(getDelimiter());
		copy.getValueList().clear();
		copy.getValueList().addAll(getValueList());
		return copy;
	}
	// -----------------------------------------------------
	// end - ICopyable Methods
	// -----------------------------------------------------

	// -----------------------------------------------------
	// begin - XML Routines for Attribute-Properties
	// -----------------------------------------------------
	/** builds the content element from the value list and stores it as this attribute's XML (the editor, on save) */
	public Element calculateAttributeXml() {
		Element content = buildAttributeXml();
		String xml = null;
		try {
			xml = XMLUtil.jdomToString(content, Format.getPrettyFormat().setOmitDeclaration(true));
		} catch (IOException e) {
			log.warn("ManagedAttribute.calculateAttributeXml failed: " + Errors.describe(e), e);
		}
		setXml(xml);
		return content;
	}

	/** the content element built from the value list, without changing the entity */
	public Element buildAttributeXml() {
		Element content = new Element("content");
		for (AttributePiece ts : getValueList()) {
			Element item = new Element("item");
			content.addContent(item);
			if (ts.getValue() != null && !ts.getValue().isEmpty()) {
				item.setText(ts.getValue());
			}
			if (ts.getLabel() != null) {
				item.setAttribute("label", ts.getLabel());
			}
			if (ts.getDateInputFormat() != null) {
				item.setAttribute("dateInputFormat", ts.getDateInputFormat());
			}
			if (ts.getDateOutputFormat() != null) {
				item.setAttribute("dateOutputFormat", ts.getDateOutputFormat());
			}
		}
		return content;
	}

	/** The length the attribute panel accepts for a delimiter. */
	public static final int MAX_DELIMITER_LENGTH = 5;

	/**
	 * Until 2026-10 a piece ({@code item}) had a type: an attribute or a literal text, which nothing but an import could
	 * enter. Literal text is gone; what it was used for, a separator between the attributes, is the delimiter's job.
	 * This converts a stored {@code content} element in place (system migration M30, imports): the text items and
	 * the type attribute are removed. It returns the delimiter to use: the given one, or, if that is blank and the
	 * label is one text (not multi-column), the separator the text items held, the most frequent one if they differed.
	 */
	public static String dropTextPieces(Element content, boolean multiColumn, String delimiter) {
		if (content == null) {
			return delimiter;
		}
		Map<String, Integer> separators = new LinkedHashMap<>();
		for (Element item : new ArrayList<>(content.getChildren("item"))) {
			if ("text".equals(item.getAttributeValue("type"))) {
				if (!item.getTextTrim().isEmpty()) {
					separators.merge(item.getTextTrim(), 1, Integer::sum);
				}
				item.detach();
			} else {
				item.removeAttribute("type");
			}
		}
		if (multiColumn || separators.isEmpty() || (delimiter != null && !delimiter.isBlank())) {
			return delimiter;
		}
		String separator = separators.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
		// as it was shown: the text stood between two default delimiters (spaces); a comma or semicolon needs none before it
		String converted = separator.equals(",") || separator.equals(";") ? separator + " " : " " + separator + " ";
		return converted.length() <= MAX_DELIMITER_LENGTH ? converted : separator.substring(0, Math.min(separator.length(), MAX_DELIMITER_LENGTH));
	}

	public void loadAttributeXml() {
		valueList = new ArrayList<>();
		if (getXml() != null) {
			Element content = null;
			try {
				content = XMLUtil.stringTojdom(getXml());
			} catch (Exception e) {
				log.warn("Attribute definition XML not read: " + Errors.describe(e), e);
			}
			if (content != null) {
				int index = 0;
				for (Element e : content.getChildren()) {
					AttributePiece t = new AttributePiece(e.getText());
					valueList.add(t);
					List<String> chooseRoot = new ArrayList<String>(dimension.getAttributes());
					t.setId(index++);
					t.setAttributeSelector(new SelectOneMenuListSelector<String>(e.getValue(), chooseRoot));
					t.setLabel(e.getAttributeValue("label"));
					t.setDateInputFormat(e.getAttributeValue("dateInputFormat"));
					t.setDateOutputFormat(e.getAttributeValue("dateOutputFormat"));
				}

			}
		} else {
			// default value
			AttributePiece ts = AttributePiece.elementPiece(getDimension().getAttributes());
			valueList.add(ts);
		}
	}
	// -----------------------------------------------------
	// end - XML Routines for Attribute-Properties
	// -----------------------------------------------------

	public synchronized List<AttributePiece> getValueList() {
		if (valueList == null) {
			loadAttributeXml();
		}
		return valueList;
	}

	@UIDisplay(pos = 4, area = "left", width = "50%", searchable = false)
	public String getNatives() {
		return getValueList().stream().map(v -> v.getValue() == null ? ":element" : v.getValue()).collect(Collectors.joining(","));
	}

	public void setValueList(List<AttributePiece> valueList) {
		this.valueList = valueList;
	}

	public String getXml() {
		return xml;
	}

	public void setXml(String xml) {
		this.xml = xml;
	}

	@UIDisplay(pos = 999, area = "right", width = "30px", searchable = false, type = "checkbox", display = "M")
	public Boolean getMultiColumn() {
		return multiColumn;
	}

	public void setMultiColumn(Boolean multiColumn) {
		this.multiColumn = multiColumn;
	}

	@Override
	@UIDisplay(pos = 9, display = "Tag", type = "tags", searchable = true, area = "right", width = "15%")
	public String getTags() {
		return tags;
	}

	@Override
	public void setTags(String tags) {
		this.tags = tags;
	}

	@Override
	public boolean isSingleTag() {
		return true;
	}

	public String getDelimiter() {
		return delimiter != null ? delimiter : "";
	}

	public void setDelimiter(String delimiter) {
		this.delimiter = delimiter;
	}

	@Override
	public int compareTo(ManagedAttribute comp) {
		return getName().compareToIgnoreCase(comp.getName());
	}

	@Override
	protected void initializeEntity(int level) {
		super.initializeEntity(level);
		switch (level) {
			case 2: {
				getDimension().initialize(2);
			}
			case 1:
			case 0:
			default:
				break;
		}
	}

	@PostLoad
	public void postLoad() {
		setOrigName(getName());
	}

	public String getOrigName() {
		return origName;
	}

	public void setOrigName(String origName) {
		this.origName = origName;
	}

	@Override
	public void applyImportContext(TransferableContext context) {
		if (context != null && context.getDimension() != null) {
			this.setDimension(context.getDimension());
		}
	}

}
