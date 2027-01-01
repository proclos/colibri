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

import java.io.File;
import java.io.InputStream;
import java.io.StringReader;

import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.TransformerFactoryConfigurationError;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;

import com.proclos.etl.core.component.ComponentRuntimeException;

public class XSLTUtil {
	private static final Logger log = LogManager.getLogger(XSLTUtil.class);

	public static Document applyXslt(Document document, String xslt) throws ComponentRuntimeException {
		StreamSource xsltSource = new StreamSource(new StringReader(xslt));
		return applyXsltCommon(document, xsltSource);
	}

	public static Document applyXslt(Document document, File xsltFile) throws ComponentRuntimeException {
		if (!xsltFile.exists()) {
			throw new ComponentRuntimeException("File " + xsltFile.getPath() + " does not exist.");
		}
		StreamSource xsltSource = new StreamSource(xsltFile);
		return applyXsltCommon(document, xsltSource);
	}

	public static Document applyXslt(Document document, InputStream stream) throws ComponentRuntimeException {
		StreamSource xsltSource = new StreamSource(stream);
		return applyXsltCommon(document, xsltSource);
	}

	/**
	 * @param document
	 * @param xsltSource
	 * @return
	 * @throws TransformerFactoryConfigurationError
	 * @throws ComponentRuntimeException
	 */
	private static Document applyXsltCommon(Document document, StreamSource xsltSource) throws TransformerFactoryConfigurationError, ComponentRuntimeException {
		TransformerFactory tFactory = TransformerFactory.newInstance();
		Transformer transformer;
		try {
			transformer = tFactory.newTransformer(xsltSource);
		} catch (TransformerConfigurationException e) {
			String msgPrefix = "javax.xml.transform.TransformerException: org.xml.sax.SAXParseException;";
			String msg = e.getMessageAndLocation();
			if (e.getMessage().startsWith(msgPrefix)) {
				msg = msg.substring(msgPrefix.length() + 1);
			}
			throw new ComponentRuntimeException("XSLT could not be parsed: " + msg, e);
		}
		DOMSource source = new DOMSource(document);
		DOMResult result = new DOMResult();
		transformer.setOutputProperty(OutputKeys.INDENT, "yes");
		transformer.setErrorListener(new XSLTTransformerListener());
		try {
			transformer.transform(source, result);
		} catch (TransformerException e) {
			throw new ComponentRuntimeException(e);
		}
		Document doc = (Document) result.getNode();
		if (log.isDebugEnabled()) {
			log.debug(XMLUtil.w3cDocumentToString(doc));
		}

		return doc;
	}

}
