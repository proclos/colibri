/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.XMLUtil;
import com.proclos.etl.core.util.Errors;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.wst.xml.xpath2.api.ResultSequence;
import org.eclipse.wst.xml.xpath2.api.XPath2Expression;
import org.eclipse.wst.xml.xpath2.processor.Engine;
import org.eclipse.wst.xml.xpath2.processor.util.DynamicContextBuilder;
import org.eclipse.wst.xml.xpath2.processor.util.StaticContextBuilder;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.ls.LSInput;
import org.w3c.dom.ls.LSResourceResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.XSDAnalyzer;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IXmlConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.StringListProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.XSLTUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class XmlFileConnection extends Connection implements IXmlConnection {

	public enum ValidationModes {
		NONE, INFO, WARNING, ERROR
	}

	private class Input implements LSInput {

		private String publicId;

		private String systemId;

		@Override
		public String getPublicId() {
			return publicId;
		}

		@Override
		public void setPublicId(String publicId) {
			this.publicId = publicId;
		}

		@Override
		public String getBaseURI() {
			return null;
		}

		@Override
		public InputStream getByteStream() {
			return null;
		}

		@Override
		public boolean getCertifiedText() {
			return false;
		}

		@Override
		public Reader getCharacterStream() {
			return null;
		}

		@Override
		public String getEncoding() {
			return null;
		}

		@Override
		public String getStringData() {
			synchronized (inputStream) {
				try {
					return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
				} catch (IOException e) {
					log.warn("Schema not read: " + Errors.describe(e), e);
					return null;
				}
			}
		}

		@Override
		public void setBaseURI(String baseURI) {
		}

		@Override
		public void setByteStream(InputStream byteStream) {
		}

		@Override
		public void setCertifiedText(boolean certifiedText) {
		}

		@Override
		public void setCharacterStream(Reader characterStream) {
		}

		@Override
		public void setEncoding(String encoding) {
		}

		@Override
		public void setStringData(String stringData) {
		}

		@Override
		public String getSystemId() {
			return systemId;
		}

		@Override
		public void setSystemId(String systemId) {
			this.systemId = systemId;
		}

		private BufferedInputStream inputStream;

		public Input(String publicId, String sysId, InputStream input) {
			this.publicId = publicId;
			this.systemId = sysId;
			this.inputStream = new BufferedInputStream(input);
		}
	}

	public class ResourceResolver implements LSResourceResolver {

		private String mainFilePath;

		public ResourceResolver(String mainFilePath) {
			this.mainFilePath = mainFilePath;
		}

		@Override
		public LSInput resolveResource(String type, String namespaceURI, String publicId, String systemId, String baseURI) {

			try {
				if (FileUtil.isRelativ(systemId)) {
					systemId = new File(mainFilePath).getCanonicalFile().getParentFile() + File.separator + systemId;
				}
				InputStream resourceAsStream = location.getInputStream(systemId, sslMode, getUser(), getPassword());
				return new Input(publicId, systemId, resourceAsStream);
			} catch (Exception e) {
				log.debug("Schema resource " + systemId + " not resolved, the parser looks itself: " + Errors.describe(e));
			}
			;
			return null;
		}
	}

	private static final Logger log = LogManager.getLogger(XmlFileConnection.class);
	private String xsdFile;
	private String xslFile;
	private ValidationModes validationMode;
	private SSLModes sslMode;
	private Document doc;
	private FileLocation fileLocation = null;
	private IFileLocation location;
	private XSDAnalyzer analyzer;

	protected String getFilename() {
		return getDatabase();
	}

	@Override
	public String getDatabase() {
		String database = super.getDatabase();
		return location.convertFilename(sslMode, database);
	}

	protected String getDatabaseString() {
		return super.getDatabase();
	}

	private Validator getValidator() throws ComponentRuntimeException {
		SchemaFactory sf = SchemaFactory.newDefaultInstance();
		String mainFilePath = location.convertFilename(sslMode, xsdFile);
		sf.setResourceResolver(new ResourceResolver(mainFilePath));
		DocumentBuilder builder;
		Document schemaDoc = null;
		location.test(mainFilePath, true, sslMode, getUser(), getPassword());
		try {
			builder = XMLUtil.dataDocumentFactory().newDocumentBuilder(); // a schema from a URL may hold external entities
			InputSource source = new InputSource(
					new InputStreamReader(location.getInputStream(mainFilePath, sslMode, getUser(), getPassword()), getFileEncoding()));
			schemaDoc = builder.parse(source);
			Schema schema = sf.newSchema(new DOMSource(schemaDoc));
			Validator validator = schema.newValidator();
			return validator;
		} catch (Exception e) {
			throw new ComponentRuntimeException("XML-File " + getFilename() + " could not be parsed: " + Errors.describe(e), e);
		}
	}

	private void validate(Document document) throws ComponentRuntimeException {
		if (hasValidator()) {
			log.debug("XSD Validation of XML document");
			try {
				Validator validator = getValidator();
				validator.validate(new DOMSource(document));
			} catch (SAXException e) {
				String message = "XSD Validation error: " + e.getMessage();
				switch (validationMode) {
				case INFO:
					log.info(message);
					break;
				case WARNING:
					log.warn(message);
					break;
				case ERROR:
					getContext().fail(log, message, null);
				default:
					;
				}
			} catch (IOException e) {
				throw new ComponentRuntimeException(e);
			}
		}
	}

	@Override
	public SSLModes getSslMode() {
		return sslMode;
	}

	/**
	 * initialize the connection by setting the file name
	 */
	@Override
	public void init() throws InitializationException {
		try {
			super.init();
			fileLocation = FileLocation.valueOf(getParameter("location", FileLocation.FILESYSTEM.toString()).toUpperCase());
			location = FileLocationManager.getHandler(fileLocation, getExecutionUserName());
			sslMode = SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.off.toString()));
			xsdFile = getParameter("xsd", null);
			xslFile = getParameter("xslt", null);
			validationMode = ValidationModes.valueOf(getParameter("validation", ValidationModes.NONE.toString()).toUpperCase());
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	protected Document open(boolean useXSLT) throws ComponentRuntimeException {
		DocumentBuilder builder;
		Document result = null;
		InputStream is = location.getInputStream(getFilename(), sslMode, getUser(), getPassword());
		try {
			builder = XMLUtil.dataDocumentFactory().newDocumentBuilder();
			builder.setErrorHandler(null);
			InputSource source = new InputSource(new InputStreamReader(is, getFileEncoding()));
			try {
				result = builder.parse(source);
			} catch (SAXParseException e) {
				if (e.getMessage().endsWith("Content is not allowed in prolog.")) {
					// Read the stream again
					log.info("Error while parsing the XML file, try to trim the illegal characters before the first '<'.");
					is = location.getInputStream(getFilename(), sslMode, getUser(), getPassword());
					source = new InputSource(new InputStreamReader(is, getFileEncoding()));
					Reader reader = source.getCharacterStream();
					int c;
					StringBuilder contents = new StringBuilder();
					boolean foundStartTag = false;
					while ((c = reader.read()) != -1) {
						char MyChar = (char) c;
						if (!foundStartTag) {
							if (MyChar == '<') {
								foundStartTag = true;
								contents.append(MyChar);
							}
							continue;
						}
						contents.append(MyChar);
					}
					result = builder.parse(new InputSource(new InputStreamReader(new ByteArrayInputStream(contents.toString().getBytes()))));
				} else {
					throw e;
				}
			}
			validate(result);
			if (xslFile != null && useXSLT) {
				log.info("Applying XSL transformation " + xslFile + " after opening XML file.");
				String resourceLocation = location.convertFilename(sslMode, xslFile);
				InputStream stream = location.getInputStream(resourceLocation, sslMode, getUser(), getPassword());
				result = XSLTUtil.applyXslt(result, stream);
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("XML-File " + getFilename() + " could not be parsed: " + Errors.describe(e), e);
		}
		return result;
	}

	/**
	 * open a connection to the XML file and parse it using DOM
	 * 
	 * @return parsed XML document
	 */
	@Override
	public Document open() throws ComponentRuntimeException {
		if (doc == null) {
			log.debug("Start reading XML-File " + getFilename());
			doc = open(true);
		}
		return doc;
	}

	@Override
	public String getFileEncoding() {
		return super.getEncoding();
	}

	@Override
	public void close() {
		doc = null;
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");
		if (selector.equals("types") && getAnalyzer() != null) {
			String header[] = { "typeName", "typeMinOccurs", "typeMaxOccurs", "elementName", "valueType", "valueName", "required", "defaultValue",
					"isAttribute", "isContent" };
			StringListProcessor p = new StringListProcessor(Arrays.asList(header));
			Map<XSDAnalyzer.ComplexType, List<XSDAnalyzer.SimpleType>> map = analyzer.getMetadata();
			for (XSDAnalyzer.ComplexType field : map.keySet()) {
				if (properties.getProperty("type") == null || properties.getProperty("type").equals(field.getTypeName())) {
					for (XSDAnalyzer.SimpleType content : map.get(field)) {
						List<String> fields = new ArrayList<>();
						fields.add(field.getTypeName());
						fields.add(String.valueOf(field.getMinOccurs()));
						fields.add(String.valueOf(field.getMaxOccurs()));
						fields.add(field.getName());
						fields.add(content.getType().getName());
						fields.add(content.getName());
						fields.add(String.valueOf(content.isRequired()));
						fields.add(content.getDefaultValue() != null ? content.getDefaultValue() : "");
						fields.add(String.valueOf(content instanceof XSDAnalyzer.Attribute));
						fields.add(String.valueOf(!(content instanceof XSDAnalyzer.Attribute)));
						p.addData(fields);
					}
				}
			}
			return initProcessor(p, Facets.OUTPUT);
		}
		throw new ComponentRuntimeException("XSD schema file must be specified for metadata functionality.");
	}

	@Override
	public XSDAnalyzer getAnalyzer() throws ComponentRuntimeException {
		if (analyzer == null && xsdFile != null) {
			try {
				String mainFilePath = location.convertFilename(sslMode, xsdFile);
				InputSource source = new InputSource(
						new InputStreamReader(location.getInputStream(mainFilePath, sslMode, getUser(), getPassword()), getFileEncoding()));
				source.setSystemId(new File(mainFilePath).getCanonicalPath());
				analyzer = new XSDAnalyzer(source);
			} catch (Exception e) {
				throw new ComponentRuntimeException("Error parsing xsd schema file " + xsdFile + ": " + Errors.describe(e), e);
			}
		}
		return analyzer;
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		try {
			if (getAnalyzer() != null) {
				MetadataCriteria[] result = new MetadataCriteria[1];
				MetadataCriteria types = new MetadataCriteria("types");
				types.addFilter("type");
				result[0] = types;
				return result;
			}
		} catch (Exception e) {
			log.error(Errors.describe(e), Errors.internal(e));
		}
		return new MetadataCriteria[0];
	}

	private String getNamespaceNeutralPath(String xpath) {
		// use XPATH2 ignore namespace feature
		StringBuilder builder = new StringBuilder();
		String[] pathElem = xpath.split("/");
		List<String> oldPaths = new ArrayList<String>();
		List<String> newPaths = new ArrayList<String>();
		for (int i = 0; i < pathElem.length; i++) {
			String s = pathElem[i];
			if (!s.isEmpty()) {
				if (!s.contains(":") && (!s.startsWith("."))) {
					newPaths.add("*:" + s);
				} else {
					newPaths.add(s);
				}
				oldPaths.add(s);
			}
		}
		int j = 0;
		int i = 0;
		while (i < xpath.length()) {
			if (xpath.charAt(i) == '/') {
				builder.append(xpath.charAt(i));
				i++;
			} else {
				builder.append(newPaths.get(j));
				i += oldPaths.get(j).length();
				j++;
			}
		}
		return builder.toString();
	}

	private List<Element> getRootNodes(Document document, String root) throws ComponentRuntimeException {
		// check here for root xpath expression matching between existing and generated.
		List<Element> result = new ArrayList<Element>();
		try {
			if (root != null) {
				StaticContextBuilder scb = new StaticContextBuilder();
				String xpathText = getNamespaceNeutralPath(root);
				XPath2Expression expr = new Engine().parseExpression(xpathText, scb);

				// Evaluates the XPath 2.0 expression, storing the result in the ResultSequence
				ResultSequence rs = expr.evaluate(new DynamicContextBuilder(scb), new Object[] { document });

				for (int i = 0; i < rs.size(); ++i) {
					result.add((Element) rs.item(i).getNativeValue());
				}
			} else {
				result.add(document.getDocumentElement());
			}
			if (result.isEmpty()) {
				log.warn("No root nodes with name '" + root + "' found in document.");
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Error while getting root nodes for XPath expression " + root + " : " + Errors.describe(e), e);
		}
		return result;
	}

	private boolean compareElements(Element e1, Element e2) {
		if (!e1.getTagName().equals(e2.getTagName())) {
			return false;
		}
		NamedNodeMap nm = e1.getAttributes();
		for (int i = 0; i < nm.getLength(); i++) {
			Attr n = (Attr) nm.item(i);
			String value = n.getTextContent();
			if (!value.equals(e2.getAttribute(n.getName()))) {
				return false;
			}
		}
		return true;
	}

	private Map<Element, List<Element>> matchNodes(Document existing, Document generated, String root) throws ComponentRuntimeException {
		List<Element> existingNodes = getRootNodes(existing, root);
		List<Element> generatedNodes = getRootNodes(generated, root);
		Map<Element, List<Element>> resultMap = new HashMap<Element, List<Element>>();
		for (Element genElem : generatedNodes) {
			List<Element> resultList = new ArrayList<Element>();
			for (Element existingElem : existingNodes) {
				Element matchElem1 = genElem;
				Element matchElem2 = existingElem;
				while (matchElem1 != null && matchElem2 != null) {
					if (compareElements(matchElem1, matchElem2)) {
						matchElem1 = (matchElem1.getParentNode() instanceof Element) ? (Element) matchElem1.getParentNode() : null;
						matchElem2 = (matchElem2.getParentNode() instanceof Element) ? (Element) matchElem2.getParentNode() : null;
					} else {
						break;
					}
				}
				if (matchElem1 == null && matchElem2 == null) { // full match
					resultList.add(existingElem);
				}
			}
			resultMap.put(genElem, resultList);
		}
		boolean hasMatches = false;
		for (List<Element> l : resultMap.values()) {
			if (!l.isEmpty()) {
				hasMatches = true;
			}
		}
		if (!hasMatches) {
			log.warn("No matches found for root: " + root);
		}
		return resultMap;
	}

	@Override
	public String getEncoding() {
		// Data is internally stored in utf8 database no matter what the original file encoding was.
		return Recoder.internalCoding;
	}

	private List<Node> getChildren(Element e) {
		List<Node> result = new ArrayList<Node>();
		NodeList children = e.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			result.add(children.item(i));
		}
		return result;
	}

	private Document updateDocument(Document document, Modes mode, String root) throws ComponentRuntimeException {
		if (mode.equals(Modes.CREATE)) {
			return document;
		}
		if (!exists()) {
			if (mode.equals(Modes.DELETE)) {
				throw new ComponentRuntimeException("Can not delete given nodes: there is no file " + getFilename());
			}
			log.info("There is no file " + getFilename() + ": Creating new document file.");
			return document;
		}
		log.info("Opening existing XML document for update.");
		// One that can't be read or parsed is an error: it would be replaced. No xslt: a previous load has applied the connection's
		Document existing = open(false);

		try {
			Map<Element, List<Element>> map = matchNodes(existing, document, root);
			switch (mode) {
			case ADD: {
				for (Element e : map.keySet()) {
					List<Node> children = getChildren(e);
					for (int i = 0; i < children.size(); i++) {
						Node imported = existing.adoptNode(children.get(i));
						for (Element target : map.get(e)) {
							target.appendChild(imported.cloneNode(true));
						}
					}
				}
				return existing;
			}
			case INSERT: {
				for (Element e : map.keySet()) {
					List<Node> children = getChildren(e);
					for (int i = 0; i < children.size(); i++) {
						Node imported = existing.adoptNode(children.get(i));
						for (Element target : map.get(e)) {
							List<Node> toBeChecked = getChildren(target);
							for (int j = 0; j < toBeChecked.size(); j++) {
								if ((toBeChecked.get(j) instanceof Element && imported instanceof Element)
										&& compareElements((Element) imported, (Element) toBeChecked.get(j))) {
									target.removeChild(toBeChecked.get(j));
								}
							}
							target.appendChild(imported.cloneNode(true));
						}
					}
				}
				return existing;
			}
			case UPDATE: {
				for (Element e : map.keySet()) {
					for (Element target : map.get(e)) {
						NodeList toBeDeleted = target.getChildNodes();
						Set<Node> deleteNodes = new HashSet<Node>();
						for (int i = 0; i < toBeDeleted.getLength(); i++) {
							deleteNodes.add(toBeDeleted.item(i));
						}
						for (Node n : deleteNodes) {
							target.removeChild(n);
						}
					}
					List<Node> children = getChildren(e);
					for (int i = 0; i < children.size(); i++) {
						Node imported = existing.adoptNode(children.get(i));
						for (Element target : map.get(e)) {
							target.appendChild(imported.cloneNode(true));
						}
					}
				}
				return existing;
			}
			case DELETE: {
				for (Element e : map.keySet()) {
					List<Node> children = getChildren(e);
					for (int i = 0; i < children.size(); i++) {
						Node imported = existing.adoptNode(children.get(i));
						for (Element target : map.get(e)) {
							List<Node> toBeChecked = getChildren(target);
							for (int j = 0; j < toBeChecked.size(); j++) {
								if (!(toBeChecked.get(j) instanceof Element) || ((toBeChecked.get(j) instanceof Element && imported instanceof Element)
										&& compareElements((Element) imported, (Element) toBeChecked.get(j)))) {
									target.removeChild(toBeChecked.get(j));
								}
							}
						}
					}
				}
				return existing;
			}
			default:
				return null;
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to update XML document from existing file: " + Errors.describe(e), e);
		}
	}

	@Override
	public Document save(Document document, Modes mode, String root, Properties properties, int bufferSizeInKB) throws ComponentRuntimeException {
		String xercesEncoding = Charset.forName(getFileEncoding()).name();
		try {
			if (xslFile != null) {
				log.info("Applying XSL transformation " + xslFile + " before saving XML file.");
				FileLocation resourceLocation = FileUtil.isURL(xslFile) ? FileLocation.URL : FileLocation.FILESYSTEM; // FileManager not supported for XSL document
				String xslFileName = FileLocationManager.getHandler(resourceLocation, getExecutionUserName()).convertFilename(sslMode, xslFile);
				InputStream stream = FileLocationManager.getHandler(resourceLocation, getExecutionUserName()).getInputStream(xslFileName, sslMode, getUser(),
						getPassword());
				document = XSLTUtil.applyXslt(document, stream);
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
		if (mode == null || (mode.equals(Modes.UPDATE) && root == null)) { // only update existing root nodes. Else create document anew.
			mode = Modes.CREATE;
		}

		// update the document from existing files depending on the mode
		document = updateDocument(document, mode, root);

		log.info("Writing XML file " + getFilename());
		try {
			TransformerFactory tFactory = TransformerFactory.newInstance();
			Transformer transformer;
			InputStream is = this.getClass().getResourceAsStream("stripSpaces.xsl");
			Source xsltSource = new StreamSource(is);
			transformer = tFactory.newTransformer(xsltSource);
			DOMSource source = new DOMSource(document);
			try (OutputStream out = getLocation().getOutputStream(getFilename(), sslMode, getUser(), getPassword())) {
				OutputStreamWriter writer = null;
				if (bufferSizeInKB == 0) {
					writer = new OutputStreamWriter(out, getFileEncoding());
				} else {
					writer = new OutputStreamWriter(new BufferedOutputStream(out, bufferSizeInKB), getFileEncoding());
				}
				StreamResult resultStream = new StreamResult(writer);
				String indent = properties.getProperty(OutputKeys.INDENT, "yes");
				transformer.setOutputProperty(OutputKeys.INDENT, indent);
				if (indent.equalsIgnoreCase("yes")) {
					transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", properties.getProperty("indent-amount", "2"));
				}
				transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, properties.getProperty(OutputKeys.OMIT_XML_DECLARATION, "no"));
				transformer.setOutputProperty(OutputKeys.ENCODING, xercesEncoding);
				transformer.transform(source, resultStream);
				writer.close();
			}

			DOMResult result = new DOMResult();
			transformer.transform(source, result);
			Document strippedDocument = (Document) result.getNode();
			validate(strippedDocument);
			return document; // return unchanged document.
		} catch (TransformerConfigurationException e) {
			throw new ComponentRuntimeException(e);
		} catch (TransformerException e) {
			throw new ComponentRuntimeException(e);
		} catch (FileNotFoundException e) {
			throw new ComponentRuntimeException("File " + getFilename() + " not found or file cannot be created: " + Errors.describe(e), e);
		} catch (IOException e) {
			throw new ComponentRuntimeException("Error writing to file " + getFilename() + ": " + Errors.describe(e), e);
		}
	}

	@Override
	public boolean hasValidator() throws ComponentRuntimeException {
		return (xsdFile != null && !validationMode.equals(ValidationModes.NONE));
	}

	@Override
	public IFileLocation getLocation() {
		return location;
	}

	@Override
	public boolean isWriteable() {
		return getLocation().isWriteable();
	}

	@Override
	public boolean exists() throws ComponentRuntimeException {
		return getLocation().exists(getFilename(), sslMode, getUser(), getPassword());
	}

}
