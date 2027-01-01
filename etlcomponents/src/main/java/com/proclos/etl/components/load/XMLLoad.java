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

package com.proclos.etl.components.load;

import com.proclos.etl.core.util.Errors;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.util.IOUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.proclos.etl.components.config.load.XMLConfigurator;
import com.proclos.etl.components.connection.XmlFileConnection;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.config.XSDAnalyzer;
import com.proclos.etl.core.config.XSDColumnConfiguration;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IXmlConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.writer.XMLWriter;
import com.proclos.etl.core.util.XMLUtil;

public class XMLLoad extends Load {

	private static final Logger log = LogManager.getLogger(XMLLoad.class);
	private String customRoot = null;
	private int bufferSizeInKB = 0;
	List<XSDColumnConfiguration> columns;
	private String defaultNamespace = null;

	public XMLLoad() {
		setConfigurator(new XMLConfigurator());
	}

	public XMLConfigurator getConfigurator() {
		return (XMLConfigurator) super.getConfigurator();
	}

	protected String getEncoding() throws ComponentRuntimeException {
		if (getConnection() != null) {
			return getConnection().getEncoding();
		}
		return null;
	}

	// get connection for writing.
	public IXmlConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IXmlConnection) && connection.getClass().equals(XmlFileConnection.class)) {
			IXmlConnection c = (IXmlConnection) connection;
			return c;
		}
		throw new ComponentRuntimeException("XML File connection is needed for load " + getName() + ".");
	}

	private void writeFromAnalyzer() throws ComponentRuntimeException {
		IProcessor processor = getProcessor();
		Row row = processor.next();
		List<XSDAnalyzer.DOMSearch> fields = row != null ? getConnection().getAnalyzer().buildFieldSearch(row, columns, customRoot) : null;
		while (row != null) {
			getConnection().getAnalyzer().buildFromRow(row, fields);
			row = processor.next();
		}
		Document document = getConnection().getAnalyzer().generateDocument();
		getConnection().save(document, getMode(), customRoot, new Properties(), bufferSizeInKB);
	}

	private void writeAdHoc() throws ComponentRuntimeException {
		IProcessor processor = getProcessor();
		Row row = processor.next();
		String rootName = customRoot;
		String pathFromRoot = "";
		if (customRoot.contains("/")) {
			String[] pathElements = customRoot.split("/");
			for (String s : pathElements) {
				if (!s.isEmpty()) {
					rootName = s;
					pathFromRoot = customRoot.substring(rootName.length() + 1);
					break;
				}
			}
		}
		List<XSDColumnConfiguration> targets = new ArrayList<>(); // not changed in the configuration: the load may run again
		for (XSDColumnConfiguration column : columns) { // preprocess attributes from xpath
			XSDColumnConfiguration cc = new XSDColumnConfiguration();
			cc.setInput(column.getInput());
			cc.setConstantInput(column.isConstantInput());
			cc.setAlwaysGenerate(column.isAlwaysGenerate());
			cc.setSkipEmpty(column.isSkipEmpty());
			cc.setAttribute(column.getAttribute());
			targets.add(cc);
			// add root for absolute path
			cc.setXpath(XMLUtil.joinPath(pathFromRoot, column.getXpath()));
			int apos = cc.getXpath().lastIndexOf("@");
			if (apos > 0) {
				cc.setAttribute(cc.getXpath().substring(apos + 1));
				cc.setXpath(cc.getXpath().substring(0, (cc.getXpath().charAt(apos - 1) == '/') ? apos - 1 : apos));
			}
		}
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			DocumentBuilder builder = factory.newDocumentBuilder();
			Document document = builder.newDocument();
			Element root = document.createElementNS(defaultNamespace, rootName);
			document.appendChild(root);
			int rootDepth = pathElements(pathFromRoot).size();
			Set<Element> ofRow = new HashSet<>(); // the elements below the root this row has made
			while (row != null) {
				ofRow.clear();
				for (XSDColumnConfiguration cc : targets) {
					final Object value;
					if (cc.isConstantInput()) {
						value = cc.getInput();
					} else {
						IColumn column = row.getColumn(cc.getInput());
						if (column == null) {
							throw new ComponentRuntimeException("Column " + cc.getInput() + " can not be found as input.");
						}
						value = column.getValue();
					}
					if (cc.isSkipped(value))
						continue;
					List<String> path = pathElements(cc.getXpath());
					Element target = root; // for an empty path
					for (int i = 0; i < path.size(); i++) {
						Element parent = target;
						boolean ownOfRow = cc.isAlwaysGenerate() && i == rootDepth;
						List<Element> children = getChildrenByName(parent, path.get(i));
						if (ownOfRow) {
							children.retainAll(ofRow);
						}
						if (i < path.size() - 1) {
							target = children.isEmpty() ? null : children.getLast();
						} else {
							target = children.reversed().stream().filter(child -> takes(child, cc.getAttribute(), value.toString())).findFirst().orElse(null);
						}
						if (target == null) {
							target = document.createElementNS(defaultNamespace, path.get(i));
							parent.appendChild(target);
							if (ownOfRow) {
								ofRow.add(target);
							}
						}
					}
					// set value to target
					if (cc.getAttribute() != null) {
						target.setAttribute(cc.getAttribute(), value.toString());
					} else {
						target.setTextContent(value.toString());
					}
				}
				row = processor.next();
			}
			getConnection().save(document, getMode(), customRoot, new Properties(), bufferSizeInKB);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	private static List<String> pathElements(String path) {
		return Arrays.stream(path.split("/")).filter(e -> !e.isEmpty()).toList();
	}

	/** Whether a value goes into this element: its attribute or text is empty or has the value already. */
	private static boolean takes(Element element, String attribute, String value) {
		String former = attribute != null ? element.getAttribute(attribute) : element.getTextContent();
		return former.isEmpty() || former.equals(value);
	}

	private static List<Element> getChildrenByName(Node parent, String childName) {
		List<Element> children = new ArrayList<>();
		for (int i = 0; i < parent.getChildNodes().getLength(); i++) {
			if (parent.getChildNodes().item(i) instanceof Element e && childName.equals(e.getLocalName())) {
				children.add(e);
			}
		}
		return children;
	}

	@Override
	public void executeLoad() {

		try {
			log.info("Starting XML load " + getName());
			if (getConnection().getAnalyzer() != null && !columns.isEmpty()) {
				writeFromAnalyzer();
			} else if (getConnection().getAnalyzer() == null && !columns.isEmpty()) {
				writeAdHoc();
			} else {
				writeTabularStructure();
			}
		} catch (Exception e) {
			getContext().fail(log, "Failed to write to XML-file: " + Errors.describe(e), Errors.internal(e));
			log.debug("", e);
		}
		log.info("Finished load " + getName());

	}

	private void writeTabularStructure() throws ComponentRuntimeException, IOException, ConfigurationException {
		XMLWriter writer = null;

		if (getMode().equals(Modes.CREATE) || !getConnection().exists()) {
			try (OutputStream out = getConnection().getLocation().getOutputStream(getConnection().getDatabase(), getConnection().getSslMode(),
					getConnection().getUser(), getConnection().getPassword())) {
				BufferedWriter bufferedWriter = FileUtil.getBufferredWriter(out, getConnection().getFileEncoding(), bufferSizeInKB);
				writer = new XMLWriter(bufferedWriter, getConnection().getFileEncoding());
				writeInXmlWriter(writer);
			}
		} else {
			try (FormerContent former = new FormerContent(getConnection(), getConnection().getDatabase(), getConnection().getSslMode(), getConnection().getUser(),
					getConnection().getPassword())) {
				try (OutputStream out = getConnection().getLocation().getOutputStream(getConnection().getDatabase(), getConnection().getSslMode(),
						getConnection().getUser(), getConnection().getPassword())) {
					BufferedWriter bufferedWriter = FileUtil.getBufferredWriter(out, getConnection().getFileEncoding(), bufferSizeInKB);
					writer = new XMLWriter(bufferedWriter, former.getFilename(), getConnection().getFileEncoding());
					writeInXmlWriter(writer);
				} catch (Exception e) {
					former.restore();
					throw new ComponentRuntimeException(Errors.describe(e), e);
				}
			}
		}
		if (writer.getLinesOut() == 0)
			log.info("No lines are written to file " + getConnection().getDatabase() + ". Source is empty.");
		else
			log.info("Lines written to file " + getConnection().getDatabase() + ": " + writer.getLinesOut());

		if (getConnection().hasValidator())
			getConnection().open();
	}

	/**
	 * @param writer
	 * @throws ComponentRuntimeException
	 */
	private void writeInXmlWriter(XMLWriter writer) throws ComponentRuntimeException {
		writer.setDataTag(customRoot, defaultNamespace);
		writer.setColumnNameAsTagName(false);
		writer.setWithProlog(true);
		writer.write(getProcessor());
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (hasConnection())
			getConnection().test();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			customRoot = getConfigurator().getRootName();
			bufferSizeInKB = 1024 * Integer.parseInt(getConfigurator().getParameter("bufferSizeInKB", "0"));
			columns = getConfigurator().getColumns();
			defaultNamespace = getConfigurator().getDefaultNamespace();
			if (getConnection().getAnalyzer() == null && !columns.isEmpty()) {
				for (XSDColumnConfiguration c : columns) {
					if (c.getXpath() == null)
						throw new InitializationException("Column definition must define xpath attribute for a connection with no xsd.");
				}
			}
			if (!columns.isEmpty()) {
				if (customRoot != null && !customRoot.startsWith("/"))
					customRoot = "/" + customRoot;
			} else {
				if (!getMode().equals(Modes.CREATE) && !getMode().equals(Modes.ADD))
					throw new InitializationException("If no columns are defined only Modes CREATE and ADD are supported");
			}

			IXmlConnection conn = getConnection();
			if (conn.getAnalyzer() == null && customRoot == null) {
				customRoot = "data";
				log.info("In Load " + getName() + " XML root element is set to default value " + customRoot);
			}
			if (!getConnection().isWriteable()) {
				throw new InitializationException("Connection with location " + getConnection().getLocation().getName() + " is not writeable.");
			}

		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
