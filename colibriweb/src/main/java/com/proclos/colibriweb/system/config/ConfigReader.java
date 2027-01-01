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

package com.proclos.colibriweb.system.config;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

public class ConfigReader {
	private static final Logger logger = LogManager.getLogger(ConfigReader.class);

	private String domain;
	private String configPath;
	private String schemaPath;

	public ConfigReader(String domain, String configPath, String schemaPath) {
		this.domain = domain;
		this.configPath = configPath;
		this.schemaPath = schemaPath;
	}

	public Document getConfigDocument() throws ModuleConfigException {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			Schema schema = getConfigSchema();
			factory.setSchema(schema);
			logger.debug("Loading module configuration from:" + configPath);
			DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setErrorHandler(new ErrorHandler());
			if (schema != null) {
				schema.newValidator().validate(new StreamSource(getConfigReader(configPath)));
			}
			Document serviceDocument = builder.parse(new InputSource(getConfigReader(configPath)));
			return serviceDocument;
		} catch (Exception e) {
			throw new ModuleConfigException(domain + " config document not valid: " + e.getMessage());
		}
	}

	private Reader getConfigReader(String name) throws UnsupportedEncodingException, FileNotFoundException {
		InputStream is = openConfigStream(name);
		if (is == null) {
			throw new FileNotFoundException(name);
		}
		return new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
	}

	private InputStream openConfigStream(String name) throws FileNotFoundException {
		File file = new File(name);
		if (file.exists()) {
			return new FileInputStream(file);
		}
		InputStream stream = ConfigReader.class.getClassLoader().getResourceAsStream(name);
		if (stream != null) {
			return stream;
		}
		throw new FileNotFoundException(name);
	}

	private Schema getConfigSchema() throws ModuleConfigException {
		if (schemaPath == null) {
			return null;
		}
		SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
		Schema schema = null;
		try {
			InputStream is = openConfigStream(schemaPath);
			schema = sf.newSchema(new StreamSource(is));
		} catch (SAXException e) {
			throw new ModuleConfigException(domain + " config schema not valid: " + e.getMessage());
		} catch (FileNotFoundException e1) {
			throw new ModuleConfigException(domain + " config schema not found: " + e1.getMessage());
		}
		return schema;
	}

	private class ErrorHandler extends DefaultHandler {
		public void error(SAXParseException e) throws SAXException {
			logger.error(e.getMessage());
			super.error(e);
		}

		public void fatalError(SAXParseException e) throws SAXException {
			logger.fatal(e.getMessage());
			super.fatalError(e);
		}

		public void warning(SAXParseException e) throws SAXException {
			logger.warn(e.getMessage());
			super.warning(e);
		}
	}

}
