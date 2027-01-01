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

package com.proclos.etl.components.config.connection;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.components.config.connection.ServiceDescriptor.MethodParameter;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.connection.ConnectionConfigurator;

public class ServiceConnectionConfigurator extends ConnectionConfigurator {

	private static final Logger log = LogManager.getLogger(ServiceConnectionConfigurator.class);
	private static final int defaultTimeOut = -1; // -1 is axis default timeout of 2 seconds. else value is given in seconds

	public ServiceDescriptor getServiceDescriptor() throws ConfigurationException {
		ServiceDescriptor descriptor = new ServiceDescriptor();
		// analyse service document
		String serviceName = getParameter("service", null);
		String wsdlURL = getParameter("wsdl", null);
		String serviceURL = getParameter("url", null);
		if (wsdlURL == null || wsdlURL.equals("")) {// a url should be defined
			throw new ConfigurationException("WSDL Url is not defined in connection " + getName());
		}
		String portName = getParameter("port", null);
		String xmlInfo = getParameter("xmlInfo", null);
		String operationName = getParameter("operation", null);
		if (operationName == null || operationName.equals("")) {// a method or operation should be defined
			throw new ConfigurationException("Operation name is not defined in connection " + getName());
		}
		List<MethodParameter> parameter = new ArrayList<MethodParameter>();
		Element parameters = getXML().getChild("parameters");
		if (parameters != null) {
			parameter.addAll(getElements(parameters.getChildren(), descriptor));
		}

		List<MethodParameter> headerParameter = new ArrayList<MethodParameter>();
		if (getXML().getChild("header") != null) {
			headerParameter.addAll(getElements(getXML().getChild("header").getChildren(), descriptor));
		}

		// set descriptor
		descriptor.setServiceName(serviceName);
		descriptor.setPortName(portName);
		descriptor.setOperationName(operationName);
		descriptor.setWsdlURL(wsdlURL);
		descriptor.setParameter(parameter);
		descriptor.setHeaderParameter(headerParameter);
		descriptor.setServiceUrl(serviceURL);
		descriptor.setXmlInfo(xmlInfo);
		descriptor.setTimeout(Integer.valueOf(getParameter("timeout", String.valueOf(defaultTimeOut))));
		String bodyXML = getParameter("bodyXML", "");
		if (!bodyXML.isEmpty()) {
			try {
				descriptor.setBody(bodyXML);
				if (descriptor.getParameter().size() > 0) {
					log.warn("Parameters will be ignored since body XML is set.");
				}
			} catch (Exception e) {
				throw new ConfigurationException("Body XML is not a valid XML Element.", e);
			}
		}

		String headerXML = getParameter("headerXML", "");
		if (!headerXML.isEmpty()) {
			try {
				descriptor.setHeader(headerXML);
				if (descriptor.getHeaderParameter().size() > 0) {
					log.warn("Header parameters will be ignored since header XML is set.");
				}
			} catch (Exception e) {
				throw new ConfigurationException("Header XML is not a valid XML Element.", e);
			}
		}

		return descriptor;
	}

	private List<MethodParameter> getElements(List<Element> parameterElements, ServiceDescriptor descriptor) {
		List<MethodParameter> parameter = new ArrayList<MethodParameter>();
		if (parameterElements != null)
			for (Element e : parameterElements) {
				MethodParameter p = descriptor.new MethodParameter();
				p.setName(e.getAttributeValue("name"));
				p.setParameters(getElements(e.getChildren(), descriptor));
				String value = e.getTextTrim();
				if (!value.isEmpty())
					p.setValue(value);
				parameter.add(p);
			}
		return parameter;
	}

}
