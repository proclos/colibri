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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.util.List;
import java.util.Properties;

import javax.xml.namespace.QName;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;

import com.proclos.etl.components.config.connection.ServiceConnectionConfigurator;
import com.proclos.etl.components.config.connection.ServiceDescriptor;
import com.proclos.etl.components.config.connection.ServiceDescriptor.MethodParameter;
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
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class ServiceConnection extends Connection implements IXmlConnection {

	private static final Logger log = LogManager.getLogger(ServiceConnection.class);
	private ServiceDescriptor descriptor;
	private SSLModes sslMode;

	public ServiceConnection() {
		setConfigurator(new ServiceConnectionConfigurator());
	}

	@Override
	public ServiceConnectionConfigurator getConfigurator() {
		return (ServiceConnectionConfigurator) super.getConfigurator();
	}

	@Override
	public void close() {
		// nothing to to here
	}

	@Override
	public Document open() throws ComponentRuntimeException {
		log.debug("Start extracting from SOAP-connection " + getName());
		checkDescriptor(descriptor);
		SOAPAdaptor adaptor = new SOAPAdaptor(descriptor, sslMode);
		Document doc = adaptor.execute(getUser(), getPassword());
		adaptor = null;
		return doc;
	}

	private WsdlDefinition.Port findPort(WsdlDefinition.Service service, String namespace) {
		for (WsdlDefinition.Port port : service.ports().values()) {
			if (port.extensionNamespaces().contains(namespace)) {
				return port;
			}
		}
		return null;
	}

	private void checkDescriptor(ServiceDescriptor descriptor) throws ComponentRuntimeException {
		WsdlDefinition definition = getWSDLDefinition(descriptor.getWsdlURL());
		String targetNamespace = definition.getTargetNamespace();
		descriptor.setTargetNamespace(targetNamespace);
		if (descriptor.getServiceName() == null) {
			if (definition.getServices().isEmpty()) {
				throw new ComponentRuntimeException("The WSDL " + descriptor.getWsdlURL() + " defines no service.");
			}
			descriptor.setServiceName(definition.getServices().keySet().iterator().next().getLocalPart());
		}

		WsdlDefinition.Service service = definition.getService(new QName(targetNamespace, descriptor.getServiceName()));
		if (service == null) { // we do not use the default service
			throw new ComponentRuntimeException("Service " + descriptor.getServiceName() + " not found, the WSDL has "
					+ definition.getServices().keySet().stream().map(QName::getLocalPart).toList() + ".");
		}
		if (descriptor.getPortName() == null) {
			WsdlDefinition.Port port = findPort(service, WsdlDefinition.SOAP11_NS);
			if (port != null) {
				descriptor.setSoapVersion(SOAPAdaptor.SOAP_11);
			} else {
				port = findPort(service, WsdlDefinition.SOAP12_NS);
				if (port != null) {
					descriptor.setSoapVersion(SOAPAdaptor.SOAP_12);
				}
			}
			if (port == null && !service.ports().isEmpty()) {
				port = service.ports().values().iterator().next();
			}
			if (port == null) {
				throw new ComponentRuntimeException("Service " + descriptor.getServiceName() + " has no port.");
			}
			descriptor.setPortName(port.name());
		}
		WsdlDefinition.Port port = service.ports().get(descriptor.getPortName());
		if (port == null) {
			throw new ComponentRuntimeException("Port " + descriptor.getPortName() + " not found, the service has " + service.ports().keySet() + ".");
		}
		List<String> operations = definition.getOperations(port);
		if (!operations.contains(descriptor.getOperationName())) {
			throw new ComponentRuntimeException("Operation " + descriptor.getOperationName() + " not found, the port has " + operations + ".");
		}
		if (descriptor.getSoapVersion() == null) {
			descriptor.setSoapVersion(port.extensionNamespaces().contains(WsdlDefinition.SOAP12_NS) ? SOAPAdaptor.SOAP_12 : SOAPAdaptor.SOAP_11);
		}
		descriptor.setSoapAction(definition.getSoapAction(port, descriptor.getOperationName()));
		if (descriptor.getServiceUrl() == null && port.address() != null) {
			descriptor.setServiceUrl(port.address());
		}
	}

	private WsdlDefinition getWSDLDefinition(String wsdlURI) throws ComponentRuntimeException {
		try {
			return WsdlDefinition.read(wsdlURI, sslMode);
		} catch (IOException e) {
			throw new ComponentRuntimeException("Error parsing wsdl file: " + Errors.describe(e) + ", please check the WSDL url in your browser.", e);
		}
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return null;
	}

	@Override
	public void init() throws InitializationException {
		try {
			super.init();
			descriptor = getConfigurator().getServiceDescriptor();
			sslMode = SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.verify.toString()));
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	@Override
	public Document save(Document document, Modes mode, String root, Properties properties, int bufferSizeInKB) throws ComponentRuntimeException {
		// Mode and root not supported by Service Connection
		if (document.getDocumentElement() == null) {
			throw new ComponentRuntimeException("Document root element is not set.");
		}
		try {
			// transform document to string
			TransformerFactory tFactory = TransformerFactory.newInstance();
			Transformer transformer;
			transformer = tFactory.newTransformer();
			DOMSource source = new DOMSource(document);
			StringWriter writer = new StringWriter();
			StreamResult resultStream = null;
			if (bufferSizeInKB == 0) {
				resultStream = new StreamResult(writer);
			} else {
				resultStream = new StreamResult(new BufferedWriter(writer, bufferSizeInKB));
			}
			transformer.setOutputProperty(OutputKeys.INDENT, properties.getProperty(OutputKeys.INDENT, "no"));
			transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, properties.getProperty(OutputKeys.OMIT_XML_DECLARATION, "yes"));
			transformer.transform(source, resultStream);
			writer.close();
			// add document string as parameter
			MethodParameter parameter = descriptor.new MethodParameter();
			parameter.setName(properties.getProperty("name", document.getDocumentElement().getNodeName()));
			parameter.setValue(new String(writer.toString().getBytes(), getEncoding()));
			descriptor.getParameter().add(parameter);
			// call service
			checkDescriptor(descriptor);
			SOAPAdaptor adaptor = new SOAPAdaptor(descriptor, sslMode);
			Document doc = adaptor.execute(getUser(), getPassword());
			adaptor = null;
			return doc;
		} catch (TransformerConfigurationException e) {
			throw new ComponentRuntimeException(e);
		} catch (TransformerException e) {
			throw new ComponentRuntimeException(e);
		} catch (IOException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	public String getFileEncoding() {
		/* TODO use it in the service if needed */
		return super.getEncoding();
	}

	@Override
	public XSDAnalyzer getAnalyzer() throws ComponentRuntimeException {
		return null;
	}

	@Override
	public boolean hasValidator() throws ComponentRuntimeException {
		return false;
	}

	@Override
	public IFileLocation getLocation() {
		return FileLocationManager.urlHandler;
	}

	@Override
	public boolean isWriteable() {
		return getLocation().isWriteable();
	}

	@Override
	public boolean exists() {
		return false;
	}

	@Override
	public SSLModes getSslMode() {
		return sslMode;
	}

}
