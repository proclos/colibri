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

import com.proclos.etl.core.util.XMLUtil;
import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Properties;

import javax.xml.parsers.DocumentBuilder;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.olingo.client.api.EdmEnabledODataClient;
import org.apache.olingo.client.api.communication.request.retrieve.ODataRawRequest;
import org.apache.olingo.client.api.communication.response.ODataRawResponse;
import org.apache.olingo.client.core.ODataClientFactory;
import org.apache.olingo.client.core.http.BasicAuthHttpClientFactory;
import org.apache.olingo.client.core.http.DefaultHttpClientFactory;
import org.apache.olingo.client.core.http.NTLMAuthHttpClientFactory;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import com.proclos.etl.components.config.connection.ODataConnectionConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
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
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class ODataConnection extends Connection implements IXmlConnection {

	private static final Logger log = LogManager.getLogger(ODataConnection.class);

	public static final String APPLICATION_JSON = "application/json";
	public static final String APPLICATION_XML = "application/xml";
	public static final String APPLICATION_ATOM_XML = "application/atom+xml";

	private String serviceUrl;
	private String requestUrl;
	private String username;
	private String password;
	private boolean isWindowsAuthentication;
	private String windowsDomain;

	public ODataConnection() {
		setConfigurator(new ODataConnectionConfigurator());
	}

	public ODataConnectionConfigurator getConfigurator() {
		return (ODataConnectionConfigurator) super.getConfigurator();
	}

	@Override
	public Object open() throws ComponentRuntimeException {
		try {

			EdmEnabledODataClient client = ODataClientFactory.getEdmEnabledClient(this.serviceUrl);
			DefaultHttpClientFactory factory = new DefaultHttpClientFactory();

			if (this.isWindowsAuthentication) {
				String hostname = InetAddress.getLocalHost().getHostName();
				factory = new NTLMAuthHttpClientFactory(username, password, hostname, windowsDomain);
			} else if (!this.username.isEmpty() && !this.password.isEmpty()) {
				factory = new BasicAuthHttpClientFactory(username, password);
			}

			client.getConfiguration().setHttpClientFactory(factory);

			URI requestUri = URI.create(this.requestUrl);

			ODataRawRequest messages = client.getRetrieveRequestFactory().getRawRequest(requestUri);
			// the connection delivers XML documents: ask for Atom (OData v4 services answer in JSON otherwise)
			messages.setAccept(APPLICATION_ATOM_XML + ", " + APPLICATION_XML + ";q=0.9");
			ODataRawResponse response = messages.execute();
			String contentType = response.getContentType();
			InputStream ins = response.getRawResponse();

			if (contentType.contains(APPLICATION_JSON)) {
				ins.close();
				throw new ComponentRuntimeException("The OData service " + serviceUrl + " answered in JSON; this connection reads XML (Atom) answers only");
			} else if (contentType.contains(APPLICATION_ATOM_XML) || contentType.contains(APPLICATION_XML)) {
				DocumentBuilder builder = XMLUtil.dataDocumentFactory().newDocumentBuilder();
				InputSource source = new InputSource(new InputStreamReader(ins, this.getFileEncoding()));
				return builder.parse(source);

			} else {
				throw new ComponentRuntimeException("Unknow content type: " + contentType);
			}

		} catch (ComponentRuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	public void close() {
	}

	public void init() throws InitializationException {
		try {
			super.init();
			this.serviceUrl = getParameter("service", null);
			this.username = getConfigurator().getUser();
			this.password = getConfigurator().getPassword();
			this.windowsDomain = getParameter("windowsDomain", null);
			this.isWindowsAuthentication = Boolean.parseBoolean(getParameter("windowsAuthentication", "false"));
			if (this.isWindowsAuthentication) {
				if (this.username.isEmpty())
					throw new InitializationException("Windows username should be given if windows authentication is used.");
				if (this.password.isEmpty())
					throw new InitializationException("Windows password should be given if windows authentication is used.");

				if (this.windowsDomain == null) {
					log.info("Using WORKGROUP as a domain.");
					this.windowsDomain = "WORKGROUP";
				}
			} else {
				if (windowsDomain != null)
					throw new InitializationException("Windows domain is only needed for windows authentication.");
			}
			this.requestUrl = requestUrl(serviceUrl, getParameter("operation", null));
		} catch (ConfigurationException e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

	/**
	 * The service address with the operation appended: its path and its query options are kept as written
	 * ({@code Products?$filter=Price gt 10}); only characters a URI does not allow there, such as spaces, are quoted.
	 */
	static String requestUrl(String serviceUrl, String operation) throws InitializationException {
		try {
			URI service = URI.create(serviceUrl);
			int q = operation.indexOf('?');
			String path = q < 0 ? operation : operation.substring(0, q);
			String query = q < 0 ? null : operation.substring(q + 1);
			String servicePath = service.getPath() == null ? "" : service.getPath();
			if (!servicePath.endsWith("/") && !path.startsWith("/")) {
				servicePath += "/";
			}
			return new URI(service.getScheme(), service.getAuthority(), servicePath + path, query, null).toASCIIString();
		} catch (URISyntaxException | IllegalArgumentException e) {
			throw new InitializationException("Invalid OData service address or operation: " + Errors.describe(e), e);
		}
	}

	@Override
	public String getFileEncoding() {
		return "UTF-8";
	}

	@Override
	public Document save(Document document, Modes mode, String root, Properties properties, int bufferSizeInKB)
			throws com.proclos.etl.core.component.ComponentRuntimeException {
		return null;
	}

	@Override
	public XSDAnalyzer getAnalyzer() throws com.proclos.etl.core.component.ComponentRuntimeException {
		return null;
	}

	@Override
	public boolean hasValidator() throws com.proclos.etl.core.component.ComponentRuntimeException {
		return false;
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws com.proclos.etl.core.component.ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return null;
	}

	@Override
	public IFileLocation getLocation() {
		return FileLocationManager.urlHandler;
	}

	@Override
	public boolean isWriteable() {
		return false;
	}

	@Override
	public boolean exists() {
		return false;
	}

	@Override
	public SSLModes getSslMode() {
		return SSLModes.off;
	}

}
