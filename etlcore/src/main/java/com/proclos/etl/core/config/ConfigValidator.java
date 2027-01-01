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

import com.proclos.etl.core.util.Errors;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Hashtable;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.input.DOMBuilder;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.ls.LSInput;
import org.w3c.dom.ls.LSResourceResolver;
import org.xml.sax.SAXException;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.util.ClassUtil;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Class for the validation of configurations according to their supplied XML-Schema Documents (xsds)
 * 
 * @author Christian Schwarzinger
 *
 */
public class ConfigValidator {

	private static ConfigValidator instance;
	private static final Logger log = LogManager.getLogger(ConfigValidator.class);
	private Hashtable<String, Validator> validators = new Hashtable<String, Validator>();
	private Hashtable<String, Document> documents = new Hashtable<String, Document>();
	private DocumentBuilder parser;

	ConfigValidator() {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setValidating(false);
		try {
			parser = factory.newDocumentBuilder();
		} catch (Exception e) {
			log.error("Failed to create ConfigValidator: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public class ResourceResolver implements LSResourceResolver {

		public LSInput resolveResource(String type, String namespaceURI, String publicId, String systemId, String baseURI) {

			// note: in this sample, the XSD's are expected to be in the root of the classpath
			InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream(systemId);
			return new Input(publicId, systemId, resourceAsStream);
		}
	}

	public class Input implements LSInput {

		private String publicId;

		private String systemId;

		public String getPublicId() {
			return publicId;
		}

		public void setPublicId(String publicId) {
			this.publicId = publicId;
		}

		public String getBaseURI() {
			return null;
		}

		public InputStream getByteStream() {
			return null;
		}

		public boolean getCertifiedText() {
			return false;
		}

		public Reader getCharacterStream() {
			return null;
		}

		public String getEncoding() {
			return null;
		}

		public String getStringData() {
			synchronized (inputStream) {
				try {
					byte[] input = new byte[inputStream.available()];
					inputStream.read(input);
					String contents = new String(input);
					return contents;
				} catch (IOException e) {
					log.warn("Schema not read: " + Errors.describe(e), e);
					return null;
				}
			}
		}

		public void setBaseURI(String baseURI) {
		}

		public void setByteStream(InputStream byteStream) {
		}

		public void setCertifiedText(boolean certifiedText) {
		}

		public void setCharacterStream(Reader characterStream) {
		}

		public void setEncoding(String encoding) {
		}

		public void setStringData(String stringData) {
		}

		public String getSystemId() {
			return systemId;
		}

		public void setSystemId(String systemId) {
			this.systemId = systemId;
		}

		public BufferedInputStream getInputStream() {
			return inputStream;
		}

		public void setInputStream(BufferedInputStream inputStream) {
			this.inputStream = inputStream;
		}

		private BufferedInputStream inputStream;

		public Input(String publicId, String sysId, InputStream input) {
			this.publicId = publicId;
			this.systemId = sysId;
			this.inputStream = new BufferedInputStream(input);
		}
	}

	/**
	 * gets the instance of the ConfigValidator
	 * 
	 * @return the COnfigValidator
	 */
	public final synchronized static ConfigValidator getInstance() {
		if (instance == null) {
			instance = new ConfigValidator();
		}
		return instance;
	}

	/**
	 * gets the XML-Schema Document (xsd) in a human readable string representation.
	 * 
	 * @param className the name of the java class to get the Schema for.
	 * @return the Schema Document in a String representation.
	 */
	public synchronized String getSchema(String className) {
		String ret = null;
		try {
			Class<?> cc = Class.forName(className);
			DOMBuilder b = new DOMBuilder();
			StringWriter writer = new StringWriter();
			XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat());
			outputter.output(b.build(getSchemaDocument(cc, false)), writer);
			ret = writer.toString();
		} catch (Exception e) {
			log.warn("No schema for " + className + ": " + Errors.describe(e), Errors.internal(e));
		}
		return ret;
	}

	/**
	 * gets the default schema document of a class with respect to its interfaces implemented. The default schema is a fallback mechanism for components not having their own schema
	 * document. The default schema document has to be stored in a file called "default.xsd" in a resource directory, which maps to the implemented interface of a class.
	 * 
	 * @param implementingClass the java class to get the default schema for.
	 * @return the Schema Document
	 * @throws SAXException
	 * @throws IOException
	 */
	private Document getDefaultSchemaDocument(Class<?> implementingClass) throws SAXException, IOException {
		InputStream is = implementingClass.getResourceAsStream("default.xsd");
		if (is == null) {
			for (Class<?> c : ClassUtil.getAllInterfaces(implementingClass)) {
				is = c.getResourceAsStream("default.xsd");
				if (is != null)
					break;
			}
		}
		if (is == null)
			throw new IOException("Default schema document for " + implementingClass + " does not exist either. Validation failed.");
		return parser.parse(is);
	}

	public synchronized Document getSchemaDocument(Class<?> implementingClass, boolean external) throws SAXException, IOException {
		String className = !external ? implementingClass.getCanonicalName() : implementingClass.getPackage().getName() + "/external";
		Document schemaDoc = documents.get(className);
		if (schemaDoc == null) {
			// get the main schema as stream
			InputStream is = implementingClass.getResourceAsStream((!external ? implementingClass.getSimpleName() : "external") + ".xsd");
			if (is == null) // fall back to default
				schemaDoc = getDefaultSchemaDocument(implementingClass);
			else // parse document from stream
				schemaDoc = parser.parse(is);

			// get resource.xsd as stream and add its content to the schema if it was included
			// remove the include
			// needed for the getComponentsTypes
			if (!external) {
				InputStream ris = getSchemaResourceDocument(implementingClass);
				if (ris != null) {
					Document schemaResourceDoc = parser.parse(ris);
					if (schemaDoc.getElementsByTagName("include").getLength() != 0) {
						schemaDoc.getDocumentElement().removeChild(schemaDoc.getElementsByTagName("include").item(0));
						NodeList children = schemaResourceDoc.getDocumentElement().getChildNodes();
						for (int i = 0; i < children.getLength(); i++) {
							Node node = children.item(i).cloneNode(true);
							Node importedNode = schemaDoc.importNode(node, true);
							schemaDoc.getDocumentElement().appendChild(importedNode);
						}
					}
				}
			}

			documents.put(className, schemaDoc);
		}
		return schemaDoc;
	}

	public synchronized InputStream getSchemaResourceDocument(Class<?> implementingClass) throws SAXException, IOException {
		// get ressource as stream
		InputStream is = implementingClass.getResourceAsStream("resource.xsd");
		if (is == null) // fall back to default
			return null;
		else // parse document from stream
			return is;
	}

	private Validator getDefaultValidator(Class<?> implementingClass) throws SAXException, IOException {
		Document schemaDoc = getDefaultSchemaDocument(implementingClass);
		SchemaFactory sf = SchemaFactory.newDefaultInstance();
		Schema schema = sf.newSchema(new DOMSource(schemaDoc));
		return schema.newValidator();
	}

	private Validator getValidator(Class<?> implementingClass, Element config) throws SAXException, IOException {
		boolean external = config.getAttributeValue("external") != null;
		String className = !external ? implementingClass.getCanonicalName() : implementingClass.getPackage().getName() + "/external";
		Validator validator = validators.get(className);
		if (validator == null) {
			Document schemaDoc = null;
			schemaDoc = getSchemaDocument(implementingClass, external);
			SchemaFactory sf = SchemaFactory.newDefaultInstance();
			Schema schema = sf.newSchema(new DOMSource(schemaDoc));
			validator = schema.newValidator();
			validators.put(className, validator);
		}
		return validator;
	}

	public String getSchemaURI(Class<?> implementingClass) {
		Document d;
		String uri = null;
		try {
			d = getSchemaDocument(implementingClass, false);
			uri = d.lookupNamespaceURI("c");
		} catch (SAXException | IOException e) {
			log.debug("No schema of " + implementingClass.getName() + ", the default namespace is used: " + Errors.describe(e));
		}
		if (uri == null)
			uri = "http://schemas.proclos.com/etlcore";
		return uri;
	}

	private String jdomToString(Element element, Class<?> implementingClass) {
		String configString = "";
		try {
			configString = XMLUtil.jdomToString(element).trim();
		} catch (IOException e) {
			log.error("Failed to convert Element to String: " + Errors.describe(e));
		}
		return configString.replaceFirst(element.getName(), element.getName() + " xmlns=\"" + getSchemaURI(implementingClass) + "\" ");
	}

	/**
	 * validates a configuration according to the schema document specified for its implementing class. If no such schema document is present, a default schema is tried to apply in a
	 * fallback mechanism. The default schema document has to be stored in a file called "default.xsd" in a resource directory, which maps to the implemented interface of a class.
	 * 
	 * @param implementingClass the java class, which implements the configuration
	 * @param config            the configuration
	 * @throws IOException,  if no valid schema documents exists
	 * @throws SAXException, if the configuration is not valid with respect to its schema document.
	 */
	private void doValidate(Class<?> implementingClass, Element config) throws IOException, SAXException {

		Validator validator = null;
		try {
			validator = getValidator(implementingClass, config);
		} catch (IOException e) {
			if (ClassUtil.implementsInterface(implementingClass, IFunction.class)) {
				log.info("Schema for class " + implementingClass + ", was not found. Using default schema instead.");
				validator = getDefaultValidator(implementingClass);
			} else {
				throw e;
			}
		}

		String configString = jdomToString(config, implementingClass);
		validator.validate(new StreamSource(new StringReader(configString)));

	}

	/**
	 * Validates a configuration against its type's schema whatever the installation's setting (colibri.settings.projects.validate):
	 * for checks of examples, e.g. those of the ETL component reference.
	 *
	 * @throws IOException  if the type has no schema
	 * @throws SAXException if the configuration doesn't match the schema
	 */
	public synchronized void validateAgainstSchema(Class<?> implementingClass, Element config) throws IOException, SAXException {
		doValidate(implementingClass, config);
	}

	private String getComponentName(Element config) {
		return config.getAttributeValue("name", "default");
	}

	private String getTypeName(Class<?> implementingClass) {
		String packageName = implementingClass.getPackage().getName();
		return packageName.substring(packageName.lastIndexOf('.') + 1);
	}

	private String rewriteValidationMessage(String message, Class<?> implementingClass) {
		message = message.substring(message.indexOf(':') + 1);
		message = message.replaceAll("\"" + getSchemaURI(implementingClass) + "\":", "");
		return message;
	}

	/**
	 * tries to validate a configuration according to the schema document specified for its implementing class. If no such schema document is present, a default schema is tried to
	 * apply in a fallback mechanism. The default schema document has to be stored in a file called "default.xsd" in a resource directory, which maps to the implemented interface of a
	 * class. If validation is turned off (colibri.settings.projects.validate) nothing is done here.
	 *
	 * @param implementingClass the java class implementing the configuration
	 * @param config            the configuration
	 * @throws ConfigurationException, if validation fails.
	 */
	public synchronized void validate(Class<?> implementingClass, Element config) throws ConfigurationException {
		if ((config != null) && Settings.getInstance().isValidationEnabled()) {
			try {
				doValidate(implementingClass, config);
			} catch (IOException e) {
				throw new ConfigurationException("Failed to find schema for class " + implementingClass.getCanonicalName() + ": " + Errors.describe(e), e);
			} catch (SAXException e) {
				throw new ConfigurationException("Failed to validate " + getTypeName(implementingClass) + " " + getComponentName(config) + ":"
						+ rewriteValidationMessage(Errors.describe(e), implementingClass), e);
			}
		}
	}

}
