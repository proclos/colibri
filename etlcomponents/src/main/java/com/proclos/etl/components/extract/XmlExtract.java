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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;

import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.eclipse.wst.xml.xpath2.api.ResultSequence;
import org.eclipse.wst.xml.xpath2.api.XPath2Expression;
import org.eclipse.wst.xml.xpath2.processor.Engine;
import org.eclipse.wst.xml.xpath2.processor.util.DynamicContextBuilder;
import org.eclipse.wst.xml.xpath2.processor.util.StaticContextBuilder;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

import com.proclos.etl.components.config.extract.XmlExtractConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IXmlConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.PersistenceUtil;

public class XmlExtract extends TableSource implements IExtract {

	private static final Logger log = LogManager.getLogger(XmlExtract.class);
	private String level;
	private ArrayList<String> fields;
	private Document xmlDoc;
	private ArrayList<String> namespaces;
	private boolean stripNamespaces = true;

	private class XmlProcessor extends Processor {

		private Row row;
		private int count;
		private ArrayList<String> header;
		private ArrayList<ArrayList<String>> data;

		private Iterator<ArrayList<String>> dataIterator;

		public XmlProcessor(int size) throws ComponentRuntimeException {
			this.setLastRow(size);
		}

		private Document stripNamespaces(Source source) throws ComponentRuntimeException {
			try {
				InputStream is = this.getClass().getResourceAsStream("stripNamespaces.xsl");
				Source xsltSource = new StreamSource(is);
				DOMResult result = new DOMResult();

				// create an instance of TransformerFactory
				TransformerFactory transFact = TransformerFactory.newInstance();
				Transformer trans = transFact.newTransformer(xsltSource);
				trans.transform(source, result);
				return (Document) result.getNode();

			} catch (TransformerException e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
		}

		/**
		 * read ALL the data and store it in the processor. All the data is stored once because when doing the first step (searching the level nodes), we retrieve all the elements that we
		 * need to read.
		 *
		 * KNOWN LIMITATION (stop/interrupt contract): the whole document is parsed/evaluated in this one call with
		 * no {@code isExecutable()} check in between, so a stop/forceStop request against the owning execution has
		 * no effect until this method returns. Bounded by document size rather than genuinely unbounded, but a
		 * large document can still make a stop request take a while to take effect.
		 */
		@SuppressWarnings("unchecked")
		protected void init() throws ComponentRuntimeException {
			try {
				xmlDoc = (Document) getConnection().open();
				if (stripNamespaces)
					xmlDoc = stripNamespaces(new DOMSource(xmlDoc));
				// String ss = xmlDoc.getDocumentElement().getElementsByTagName("rows").item(0).getChildNodes().item(1).getChildNodes().item(1).getTextContent();
				// log.info(XMLUtil.w3cDocumentToString(xmlDoc));
				// the data in the xmlfile
				data = new ArrayList<ArrayList<String>>();

				StaticContextBuilder scb = new StaticContextBuilder();
				// set namespaces
				for (int i = 0; i < namespaces.size();) {
					scb.withNamespace(namespaces.get(i), namespaces.get(i + 1));
					i = i + 2;
				}
				Engine engine = new Engine();
				XPath2Expression expr = engine.parseExpression(level, scb);

				// Evaluates the XPath 2.0 expression, storing the result in the ResultSequence
				ResultSequence levelElements = expr.evaluate(new DynamicContextBuilder(scb), new Object[] { xmlDoc });

				if (levelElements.size() == 0)
					log.info("No XML nodes found with XPath-expression: " + level);

				// set the header
				ArrayList<String> row = new ArrayList<String>();
				for (String field : fields)
					row.add(field);
				header = (ArrayList<String>) row.clone();

				// prepare the XPath queries
				XPath2Expression[] fieldExpressions = new XPath2Expression[fields.size()];
				for (int i = 0; i < fieldExpressions.length; i++) {
					XPath2Expression fieldExp = engine.parseExpression(fields.get(i), scb);
					fieldExpressions[i] = fieldExp;
				}

				// set the data
				for (int i = 0; i < levelElements.size(); i++) {
					Node levelNode = (Node) levelElements.item(i).getNativeValue();
					row.clear();
					for (int j = 0; j < fieldExpressions.length; j++) {
						XPath2Expression fieldExp = fieldExpressions[j];
						DynamicContextBuilder context = new DynamicContextBuilder(scb);
						ResultSequence nodeElements = fieldExp.evaluate(context, new Object[] { levelNode });
						if (nodeElements.size() > 0) {
							row.add(nodeElements.first().getStringValue());
							if (nodeElements.size() > 1)
								log.warn("Several nodes retrieved from xpath " + fields.get(j) + " in some directory nodes, only the first one will be read.");
						} else {
							row.add(null);
						}
					}
					data.add((ArrayList<String>) row.clone());

					if (getLastRow() != 0 && i >= getLastRow())
						break;
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
			dataIterator = data.iterator();
			xmlDoc = null;
			row = PersistenceUtil.getColumnDefinition(getAliasMap(), getColumns(header));
			row.setAliases(getAliasMap());
		}

		protected boolean fillRow(Row row) throws Exception {
			if (data != null && dataIterator.hasNext()) {
				count++;
				ArrayList<String> dataRow = (ArrayList<String>) dataIterator.next();
				if (dataRow != null) {
					try {
						for (int j = 0; j < dataRow.size(); j++) {
							row.getColumn(j).setValue(dataRow.get(j));
						}
					} catch (Exception e) {
						fail(log, "Error in export cell: " + count + " " + Errors.describe(e), Errors.internal(e));
					}
				}
				return true;
			} else { // finished ... do some cleanup
				dataIterator = null;
				data = null;
				count = 0;
				row = null;
				getConnection().close();
				return false;
			}
		}

		protected Row getRow() {
			return row;
		}

		@Override
		protected void cleanUp() {

		}

	}

	public XmlExtract() {
		setConfigurator(new XmlExtractConfigurator());
	}

	public XmlExtractConfigurator getConfigurator() {
		return (XmlExtractConfigurator) super.getConfigurator();
	}

	private String[] getColumns(ArrayList<String> header) {

		String[] names = new String[header.size()];
		for (int i = 0; i < names.length; i++) {
			names[i] = header.get(i);
		}
		return names;
	}

	public IXmlConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IXmlConnection))
			return (IXmlConnection) connection;
		throw new ComponentRuntimeException("XML File connection is needed for extract " + getName() + ".");
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new XmlProcessor(size), Facets.OUTPUT);
		return processor;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row row = PersistenceUtil.getColumnDefinition(fields);
		row.setAliases(getAliasMap());
		return row;
	}

	public void init() throws InitializationException {
		super.init();
		try {
			level = getConfigurator().getLevel();
			fields = getConfigurator().getFields();
			namespaces = getConfigurator().getNamespaces();
			stripNamespaces = namespaces.isEmpty();
		} catch (ConfigurationException e) {
			throw new InitializationException("Can not initialise extract " + getName() + ":" + Errors.describe(e), e);
		}
	}

}
