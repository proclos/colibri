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

import java.text.DateFormat;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

import org.apache.commons.lang3.StringUtils;

public class LocaleUtil {

	private static String defaultLanguage = "de";
	private static String defaultCountry = "DE";
	private static String defaultCurrency = "€";
	public static final String CURRENCYPLACEHOLDER = "¤";
	public static final String DEFAULT_NUMBERFORMAT = "#,##0.00";
	private static final LocaleUtil instance = new LocaleUtil(); // after the static fields it may come to rely on

	public static LocaleUtil getInstance() {
		return instance;
	}


	public Locale getLocale() {
		return new Locale(defaultLanguage, defaultCountry);
	}

	public Locale getLocale(String languageTag) {
		if (languageTag != null) {
			Locale locale = Locale.forLanguageTag(languageTag);
			return locale;
		} else {
			return new Locale(defaultLanguage, defaultCountry);
		}
	}

	public static String getDefaultLanguage() {
		return defaultLanguage;
	}

	public static void setDefaultLanguage(String defaultLanguage) {
		LocaleUtil.defaultLanguage = defaultLanguage;
	}

	public static String getDefaultCountry() {
		return defaultCountry;
	}

	public static void setDefaultCountry(String defaultCountry) {
		LocaleUtil.defaultCountry = defaultCountry;
	}

	public static String getDefaultCurrency() {
		return defaultCurrency;
	}

	public static void setDefaultCurrency(String defaultCurrency) {
		LocaleUtil.defaultCurrency = defaultCurrency;
	}

	public String getCurrencySymbol(Locale locale) {
		String currency = defaultCurrency;
		if (locale != null) {
			try {
				currency = Currency.getInstance(locale).getSymbol(locale);
			} catch (Exception e) {
				// ignore
			}
		}
		return currency;
	}

	public String checkPattern(DecimalFormat df, Locale locale) {
		return df.toPattern().replace(CURRENCYPLACEHOLDER, getCurrencySymbol(locale));
	}

	public String checkFormat(NumberFormat df, Locale locale, Object input) {
		return df.format(withoutNegativeZero(df, input)).replace(CURRENCYPLACEHOLDER, getCurrencySymbol(locale));
	}

	/**
	 * A negative value the format rounds to zero is formatted as zero: a sum of the parallel engine read can come out as
	 * -1e-12 instead of 0 (its adding order varies), which DecimalFormat shows as "-0,00".
	 */
	static Object withoutNegativeZero(NumberFormat df, Object input) {
		if (input instanceof Number n) {
			double d = n.doubleValue();
			if (Math.copySign(1.0, d) < 0 && d > -1 && df.format(-d).equals(df.format(0))) { // -0.0 too
				return 0;
			}
		}
		return input;
	}

	public boolean currencyUsed(String pattern, Locale locale) {
		return pattern.contains(getCurrencySymbol(locale)) || pattern.contains(CURRENCYPLACEHOLDER);
	}

	public String getGenericPattern(String pattern) {
		if (pattern != null) {
			pattern = pattern.replace("€", CURRENCYPLACEHOLDER); // TODO remove - this is for backwards compatibility
			pattern = StringUtils.normalizeSpace(pattern);
			pattern = StringUtils.deleteWhitespace(pattern);
		}
		return pattern;
	}

	public String getDefaultDatePattern() {
		DateFormat dateFormat = DateFormat.getDateInstance(DateFormat.SHORT, getLocale());
		SimpleDateFormat simple = (SimpleDateFormat) dateFormat;
		String pattern = simple.toPattern().replaceAll("\\byy\\b", "yyyy");
		return pattern;
	}

	public List<String> getCommonDateFormatPatterns() {
		List<String> result = new ArrayList<>();
		result.add("dd.MM.yyyy");
		result.add("yyyy-MM-dd");
		return result;
	}

}
