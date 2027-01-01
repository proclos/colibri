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

package com.proclos.etl.core.config;

import com.proclos.etl.core.util.XMLUtil;
import com.proclos.etl.core.util.Errors;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import org.jdom2.Document;
import org.jdom2.JDOMException;

import com.proclos.etl.core.component.ConfigurationException;

/**
 * Reader Class for XML
 * 
 * @author Christian Schwarzinger
 *
 */
public class XMLReader {

	private URL url;

	public XMLReader() {
	}

	/**
	 * gets an XML-Document from a file
	 * 
	 * @param filename
	 * @return the XML Document
	 * @throws ConfigurationException
	 */
	public Document readDocument(String filename) throws ConfigurationException {
		try {
			URL url = URI.create(filename).toURL();
			return readDocument(url);
		} catch (Exception e) {
			// not a URL: read as a file below
		}

		try {
			File f = new File(filename);
			if (f.exists()) {
				return readDocument(f.toURI().toURL());
			}
			InputStream stream = XMLReader.class.getClassLoader().getResourceAsStream(filename);
			if (stream != null) {
				try (Reader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
					return readDocument(reader);
				}
			}
			throw new IOException("Resource not found: " + filename);
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
	}

	/**
	 * gets an XML-Document from a file
	 * 
	 * @param reader
	 *            Reader that contains that String
	 * @return the XML Document
	 * @throws ConfigurationException
	 */
	public Document readDocument(Reader reader) throws ConfigurationException {
		try {
			Document document = XMLUtil.saxBuilder().build(reader);
			return document;
		} catch (Exception e) {
			throw new ConfigurationException(Errors.describe(e), e);
		}
	}

	/**
	 * gets the URL of the XML resource read by this reader
	 * 
	 * @return the URL
	 */
	public URL getURL() {
		return url;
	}

	/**
	 * reads a XML Document from an URL
	 * 
	 * @param url
	 * @return the XML Document
	 * @throws IOException
	 * @throws JDOMException
	 */
	private Document readDocument(URL url) throws IOException, JDOMException {
		this.url = url;
		InputStreamReader isr = new InputStreamReader(url.openStream(), "UTF8");
		Reader r = new BufferedReader(isr);
		Document document = XMLUtil.saxBuilder().build(r);
		r.close();
		isr.close();
		return document;
	}
}
