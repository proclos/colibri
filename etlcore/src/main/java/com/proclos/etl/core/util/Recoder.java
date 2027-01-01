/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.util;

import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class Recoder {

	public final static String internalCoding = "UTF8";
	private boolean recoding = false;
	private String sourceEncoding = internalCoding;
	private String targetEncoding = internalCoding;

	public static boolean needsRecoding(String sourceEncoding, String targetEncoding) {
		if (sourceEncoding == null)
			sourceEncoding = internalCoding;
		if (targetEncoding == null)
			targetEncoding = internalCoding;
		Charset source = Charset.forName(sourceEncoding);
		Charset target = Charset.forName(targetEncoding);
		return !source.equals(target);
	}

	public void setRecoding(String sourceEncoding, String targetEncoding) {
		if (sourceEncoding != null)
			this.sourceEncoding = sourceEncoding;
		if (targetEncoding != null)
			this.targetEncoding = targetEncoding;
		Charset source = Charset.forName(sourceEncoding);
		Charset target = Charset.forName(targetEncoding);
		recoding = !source.equals(target);
	}

	public boolean isRecoding() {
		return recoding;
	}

	private String doRecode(Object s) {
		StringBuffer data = new StringBuffer("");
		try {
			// Compensate for Character Encoding
			data.append(new String(s.toString().getBytes(sourceEncoding), targetEncoding));
		} catch (UnsupportedEncodingException e) {
			return s.toString();
		}
		;
		return data.toString();
	}

	public String recode(String s) {
		if ((!recoding) || (s == null))
			return s;
		return doRecode(s);
	}
}
