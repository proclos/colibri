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

package com.proclos.etl.components.load;

import com.proclos.etl.core.util.Errors;

import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;

import com.proclos.etl.components.config.load.XMLTreeConfigurator;
import com.proclos.etl.components.connection.XmlFileConnection;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.connection.IXmlConnection;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.node.xml.XMLDeNormalizer;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;
import com.proclos.joc.IDimension;

public class XMLTreeLoad extends Load {

	private static final Logger log = LogManager.getLogger(XMLTreeLoad.class);
	private String root;
	private XMLDeNormalizer denormalizer;
	private int bufferSizeInKB = 0;

	public XMLTreeLoad() {
		setConfigurator(new XMLTreeConfigurator());
	}

	public XMLTreeConfigurator getConfigurator() {
		return (XMLTreeConfigurator) super.getConfigurator();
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

	@Override
	public void executeLoad() {
		try {
			log.info("Starting XML Tree load " + getName());
			IDimension input = ((ITreeSource) getView().getBaseSource()).generate().getManager();
			initTreeProcessor(new TreeManagerProcessor(input), Facets.INPUT);
			Document document = denormalizer.denormalize(input);
			getConnection().save(document, getMode(), root, new Properties(), bufferSizeInKB);
		} catch (Exception e) {
			getContext().fail(log, "Failed to write to file: " + Errors.describe(e), Errors.internal(e));
			log.debug("", e);
		}
		log.info("Finished load " + getName());
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (hasConnection())
			getConnection().test();
	}

	protected ConnectionManager getConnectionManager() {
		return (ConnectionManager) getManager(ITypes.Connections);
	}

	public void init() throws InitializationException {
		super.init();
		try {
			root = getParameter("root", null);
			if (root != null && !root.startsWith("/"))
				root = "/" + root;
			if (getMode().equals(Modes.CREATE) && root != null) {
				throw new InitializationException(
						"Root node is only used for update of existing XML document so it cannot be used in mode " + Modes.CREATE.toString());
			}

			denormalizer = getConfigurator().getDenormalizer();
			if (!getView().isTreeBased()) {
				throw new InitializationException("XMLTree Load needs tree based source.");
			}
			bufferSizeInKB = 1024 * Integer.parseInt(getConfigurator().getParameter("bufferSizeInKB", "0"));

			if (!FileLocation.FILESYSTEM.toString().equals(getConnection().getLocation().getName())) {
				throw new InitializationException("Only XML files with location FileSystem can be used in a XMLTree load.");
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
