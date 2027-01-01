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

import java.util.List;

public class ServiceDescriptor {

	public class MethodParameter {
		private String name;
		private String value;
		private List<MethodParameter> parameters;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public String getValue() {
			return value;
		}

		public void setValue(String value) {
			this.value = value;
		}

		public void setParameters(List<MethodParameter> parameters) {
			this.parameters = parameters;
		}

		public List<MethodParameter> getParameters() {
			return parameters;
		}
	}

	private String serviceName;
	private String portName;
	private String operationName;
	private String wsdlURL;
	private String serviceUrl;
	private String targetNamespace;
	private boolean xmlInfo = false;
	private List<MethodParameter> parameter;
	private List<MethodParameter> headerParameter;
	private String body;
	private String header;
	private Integer timeout;
	private String soapVersion;
	private String soapAction;

	public String getServiceName() {
		return serviceName;
	}

	public void setServiceName(String serviceName) {
		this.serviceName = serviceName;
	}

	public String getPortName() {
		return portName;
	}

	public void setPortName(String portName) {
		this.portName = portName;
	}

	public String getOperationName() {
		return operationName;
	}

	public void setOperationName(String operationName) {
		this.operationName = operationName;
	}

	public String getWsdlURL() {
		return wsdlURL;
	}

	public void setWsdlURL(String wsdlURL) {
		this.wsdlURL = wsdlURL;
	}

	public List<MethodParameter> getParameter() {
		return parameter;
	}

	public void setParameter(List<MethodParameter> parameter) {
		this.parameter = parameter;
	}

	public String getTargetNamespace() {
		return targetNamespace;
	}

	public void setTargetNamespace(String targetNamespace) {
		this.targetNamespace = targetNamespace;
	}

	public void setXmlInfo(String xmlInfo) {
		this.xmlInfo = Boolean.valueOf(xmlInfo);
	}

	public boolean getXmlInfo() {
		return xmlInfo;
	}

	public void setServiceUrl(String serviceUrl) {
		this.serviceUrl = serviceUrl;
	}

	public String getServiceUrl() {
		return serviceUrl;
	}

	public void setHeaderParameter(List<MethodParameter> headerParameter) {
		this.headerParameter = headerParameter;
	}

	public List<MethodParameter> getHeaderParameter() {
		return headerParameter;
	}

	public String getBody() {
		return body;
	}

	public void setBody(String body) {
		this.body = body;
	}

	public String getHeader() {
		return header;
	}

	public void setHeader(String header) {
		this.header = header;
	}

	public Integer getTimeout() {
		return timeout;
	}

	public void setTimeout(Integer timeout) {
		this.timeout = timeout;
	}

	/** The operation's SOAP action, from the WSDL's binding; null when the WSDL gives none. */
	public String getSoapAction() {
		return soapAction;
	}

	public void setSoapAction(String soapAction) {
		this.soapAction = soapAction;
	}

	public String getSoapVersion() {
		return soapVersion;
	}

	public void setSoapVersion(String soapVersion) {
		this.soapVersion = soapVersion;
	}

}
