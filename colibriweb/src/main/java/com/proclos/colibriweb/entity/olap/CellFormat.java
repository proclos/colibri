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

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.Locale;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.ITransferable;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.olap.LocaleUtil;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;

@Entity
public class CellFormat extends BaseEntity implements ICopyable<CellFormat>, ITransferable {

	private static final Logger log = LogManager.getLogger(CellFormat.class);

	private static final long serialVersionUID = -8532349990576928171L;
	public static final Double DEFAULT_NUMBERFORMAT_LABEL = 1234.56;
	private static final Locale INTERNALLOCALE = Locale.GERMANY;

	private Boolean currencyUsed = false;
	private Boolean groupingUsed = false;
	private Boolean percentUsed = false;
	private Integer maximumFractionDigits = 2;
	private Integer minimumFractionDigits = 2;
	private Integer minimumIntegerDigits = 1;
	private Double label = 1234.56;

	public CellFormat() {
	}

	public CellFormat(String pattern, Double label) {
		fromPattern(pattern, label);
	}

	public String getName() {
		return getRawPattern();
	}

	@Override
	public boolean equals(Object _obj) {
		if (_obj != null && !(_obj instanceof CellFormat)) {
			return false;
		}
		CellFormat obj = (CellFormat) _obj;
		if (obj != null) {
			if (!getCurrencyUsed().equals(obj.getCurrencyUsed())) {
				return false;
			}
			if (!getGroupingUsed().equals(obj.getGroupingUsed())) {
				return false;
			}
			if (!getPercentUsed().equals(obj.getPercentUsed())) {
				return false;
			}
			if (!getMaximumFractionDigits().equals(obj.getMaximumFractionDigits())) {
				return false;
			}
			if (!getMinimumFractionDigits().equals(obj.getMinimumFractionDigits())) {
				return false;
			}
			if (!getMinimumIntegerDigits().equals(obj.getMinimumIntegerDigits())) {
				return false;
			}
			if (!getLabel().equals(obj.getLabel())) {
				return false;
			}
		}
		return super.equals(obj);
	}

	@UIDisplay(pos = 4, display = "Currency", width = "100px")
	public Boolean getCurrencyUsed() {
		return currencyUsed;
	}

	public void setCurrencyUsed(Boolean currencyUsed) {
		this.currencyUsed = currencyUsed;
	}

	@UIDisplay(pos = 2, display = "Grouping", width = "100px")
	public Boolean getGroupingUsed() {
		return groupingUsed;
	}

	public void setGroupingUsed(Boolean groupingUsed) {
		this.groupingUsed = groupingUsed;
	}

	@UIDisplay(pos = 5, display = "MaxFrac", width = "100px")
	public Integer getMaximumFractionDigits() {
		return maximumFractionDigits;
	}

	public void setMaximumFractionDigits(Integer maximumFractionDigits) {
		this.maximumFractionDigits = maximumFractionDigits;
	}

	@UIDisplay(pos = 6, display = "MinFrac", width = "100px")
	public Integer getMinimumFractionDigits() {
		return minimumFractionDigits;
	}

	public void setMinimumFractionDigits(Integer minimumFractionDigits) {
		this.minimumFractionDigits = minimumFractionDigits;
	}

	@UIDisplay(pos = 7, display = "MinInt", width = "100px")
	public Integer getMinimumIntegerDigits() {
		return minimumIntegerDigits;
	}

	public void setMinimumIntegerDigits(Integer minimumIntegerDigits) {
		this.minimumIntegerDigits = minimumIntegerDigits;
	}

	@UIDisplay(pos = 3, display = "percent", width = "100px")
	public Boolean getPercentUsed() {
		return percentUsed;
	}

	public void setPercentUsed(Boolean percentUsed) {
		this.percentUsed = percentUsed;
	}

	public NumberFormat getNumberFormat(Locale locale) {
		NumberFormat format = null;
		if (Boolean.TRUE.equals(getPercentUsed())) {
			format = NumberFormat.getPercentInstance(locale);
		} else if (Boolean.TRUE.equals(getCurrencyUsed())) {
			format = NumberFormat.getCurrencyInstance(locale);
		} else {
			format = NumberFormat.getNumberInstance(locale);
		}
		groupLikeAmounts(format);
		format.setMaximumIntegerDigits(12);
		format.setMaximumFractionDigits(Math.min(getMaximumFractionDigits(), 8));
		format.setMinimumFractionDigits(Math.min(getMinimumFractionDigits(), 8));
		format.setMinimumIntegerDigits(Math.min(getMinimumIntegerDigits(), 12));
		format.setGroupingUsed(Boolean.TRUE.equals(getGroupingUsed()));
		if (format.getMaximumFractionDigits() == 8) {
			log.debug("Number format " + getName() + " has 8 fraction digits, the most shown");
		}
		return format;
	}

	/**
	 * One grouping separator per language: where a locale groups plain numbers differently from amounts (de-AT:
	 * "1 234 567" but "€ 1.234.567"), numbers and percentages take the separator of the amounts, so a View shows
	 * "7.278" next to "€ 620.861,70".
	 */
	private static void groupLikeAmounts(NumberFormat format) {
		if (format instanceof DecimalFormat) {
			DecimalFormat df = (DecimalFormat) format;
			DecimalFormatSymbols symbols = df.getDecimalFormatSymbols();
			if (symbols.getGroupingSeparator() != symbols.getMonetaryGroupingSeparator()) {
				symbols.setGroupingSeparator(symbols.getMonetaryGroupingSeparator());
				df.setDecimalFormatSymbols(symbols);
			}
		}
	}

	@UIDisplay(pos = 8, area = "center", searchable = true)
	public Double getLabel() {
		return label != null ? label : DEFAULT_NUMBERFORMAT_LABEL;
	}

	public void setLabel(Double label) {
		this.label = label;
	}

	@UIDisplay(pos = 1, display = "Pattern", link = true, width = "150px")
	public String getRawPattern() {
		NumberFormat f = getNumberFormat(INTERNALLOCALE);
		if (f instanceof DecimalFormat) {
			DecimalFormat df = (DecimalFormat) f;
			return LocaleUtil.getInstance().getGenericPattern(df.toPattern());
		}
		return LocaleUtil.DEFAULT_NUMBERFORMAT;
	}

	public String getLabel(Locale locale) {
		NumberFormat format = getNumberFormat(locale);
		return LocaleUtil.getInstance().checkFormat(format, locale, getLabel());
	}

	public String getLabel(String langage) {
		return getLabel(LocaleUtil.getInstance().getLocale(langage));
	}

	public void fromPattern(String pattern, Double label) {
		DecimalFormat format = new DecimalFormat(pattern);
		setMaximumFractionDigits(format.getMaximumFractionDigits());
		setMinimumFractionDigits(format.getMinimumFractionDigits());
		setMinimumIntegerDigits(format.getMinimumIntegerDigits());
		setGroupingUsed(format.isGroupingUsed());
		setPercentUsed(pattern.contains("%"));
		setCurrencyUsed(LocaleUtil.getInstance().currencyUsed(pattern, INTERNALLOCALE));
		if (label != null) {
			setLabel(label);
		}
	}

	@Override
	public Element toXml() throws ExportException {
		Element element = new Element("numberformat");
		element.setAttribute("label", getLabel().toString());
		element.setAttribute("pattern", getRawPattern());
		return element;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
		String l = element.getAttributeValue("label");
		if (l != null) {
			try {
				setLabel(Double.valueOf(l));
			} catch (Exception e) {
				// not a number: no label
			}
		}
		fromPattern(element.getAttributeValue("pattern"), getLabel());
	}

	@Override
	public CellFormat copyOf() {
		return copyOf(new CellFormat());
	}

	@Override
	public <S extends CellFormat> S copyOf(S copy) {
		copy.setCurrencyUsed(getCurrencyUsed());
		copy.setGroupingUsed(getGroupingUsed());
		copy.setLabel(getLabel());
		copy.setMaximumFractionDigits(getMaximumFractionDigits());
		copy.setMinimumFractionDigits(getMinimumFractionDigits());
		copy.setMinimumIntegerDigits(getMinimumIntegerDigits());
		copy.setPercentUsed(getPercentUsed());
		return copy;
	}

}
