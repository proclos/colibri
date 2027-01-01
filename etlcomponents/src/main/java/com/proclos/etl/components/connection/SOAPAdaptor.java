/*
 * Copyright (C) 2008-2014 Jedox AG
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.Text;
import org.xml.sax.InputSource;

import com.proclos.etl.components.config.connection.ServiceDescriptor;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * Calls a SOAP operation: builds the envelope (SOAP 1.1 or 1.2) from the descriptor's header and body, posts it to the
 * service's address and returns the answer's envelope as a DOM document. Plain HTTP (HttpURLConnection, with the Soap
 * connection's {@code ssl} mode by {@link SSLUtil#apply}), no JAX-WS runtime (since 2026-12-17).
 */
public class SOAPAdaptor {

	public static final String SOAP_11 = "SOAP 1.1";
	public static final String SOAP_12 = "SOAP 1.2";
	static final String ENVELOPE_11 = "http://schemas.xmlsoap.org/soap/envelope/";
	static final String ENVELOPE_12 = "http://www.w3.org/2003/05/soap-envelope";
	private static final String XSI = XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI;
	private static final int MAX_ERROR_TEXT = 500;
	private static final int MAX_REDIRECTS = 3;

	private final ServiceDescriptor descriptor;
	private static final Logger log = LogManager.getLogger(SOAPAdaptor.class);

	private final SSLModes ssl;

	public SOAPAdaptor(ServiceDescriptor descriptor) {
		this(descriptor, SSLModes.verify);
	}

	/** With the connection's {@code ssl} mode for an https service. */
	public SOAPAdaptor(ServiceDescriptor descriptor, SSLModes ssl) {
		this.descriptor = descriptor;
		this.ssl = ssl;
	}

	/** The request envelope (package visible for tests). */
	Document request() throws ComponentRuntimeException {
		boolean soap12 = SOAP_12.equals(descriptor.getSoapVersion());
		String envelopeNs = soap12 ? ENVELOPE_12 : ENVELOPE_11;
		String tns = descriptor.getTargetNamespace() == null ? "" : descriptor.getTargetNamespace();
		Document doc = newBuilder().newDocument();
		Element envelope = doc.createElementNS(envelopeNs, "soap:Envelope");
		doc.appendChild(envelope);
		Element header = (Element) envelope.appendChild(doc.createElementNS(envelopeNs, "soap:Header"));
		Element body = (Element) envelope.appendChild(doc.createElementNS(envelopeNs, "soap:Body"));

		if (descriptor.getHeader() != null) {
			header.appendChild(literal(doc, descriptor.getHeader(), "headerXML"));
		} else {
			for (ServiceDescriptor.MethodParameter parameter : list(descriptor.getHeaderParameter())) {
				header.appendChild(parameter(doc, tns, parameter));
			}
		}
		if (descriptor.getBody() != null) {
			body.appendChild(literal(doc, descriptor.getBody(), "bodyXML"));
		} else {
			Element method = (Element) body.appendChild(doc.createElementNS(tns, "m:" + descriptor.getOperationName()));
			for (ServiceDescriptor.MethodParameter parameter : list(descriptor.getParameter())) {
				method.appendChild(parameter(doc, tns, parameter));
			}
		}
		if (!header.hasChildNodes()) {
			envelope.removeChild(header);
		}
		return doc;
	}

	/** The SOAP action: the WSDL binding's, else (as before) target namespace + "/" + operation. */
	String soapAction() {
		if (descriptor.getSoapAction() != null) {
			return descriptor.getSoapAction();
		}
		String namespace = descriptor.getTargetNamespace() == null ? "" : descriptor.getTargetNamespace();
		return (namespace.endsWith("/") ? namespace : namespace + "/") + descriptor.getOperationName();
	}

	private Element parameter(Document doc, String tns, ServiceDescriptor.MethodParameter parameter) {
		Element value = doc.createElementNS(tns, "m:" + parameter.getName());
		if (list(parameter.getParameters()).isEmpty()) {
			if (parameter.getValue() == null) {
				value.setAttributeNS(XSI, "xsi:nil", "true");
			} else {
				value.setTextContent(parameter.getValue());
			}
		} else {
			for (ServiceDescriptor.MethodParameter p : parameter.getParameters()) {
				value.appendChild(parameter(doc, tns, p));
			}
		}
		return value;
	}

	private static java.util.List<ServiceDescriptor.MethodParameter> list(java.util.List<ServiceDescriptor.MethodParameter> parameters) {
		return parameters == null ? java.util.List.of() : parameters;
	}

	private Node literal(Document doc, String xml, String option) throws ComponentRuntimeException {
		try {
			return doc.importNode(newBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement(), true);
		} catch (Exception e) {
			throw new ComponentRuntimeException("The connection's " + option + " is not well-formed XML: " + Errors.describe(e), e);
		}
	}

	public Document execute(String username, String password) throws ComponentRuntimeException {
		String endpoint = descriptor.getServiceUrl() != null ? descriptor.getServiceUrl() : descriptor.getWsdlURL();
		boolean soap12 = SOAP_12.equals(descriptor.getSoapVersion());
		byte[] payload = serialize(request(), false).getBytes(StandardCharsets.UTF_8);
		Document document = null;
		for (int redirects = 0; document == null; redirects++) {
			Answer answer = post(endpoint, payload, soap12, username, password);
			if (answer.location() != null && redirects < MAX_REDIRECTS) {
				// a POST is not followed by HttpURLConnection across http -> https; the service moved: post again
				log.debug("Soap service " + endpoint + " redirects to " + answer.location());
				endpoint = redirectTarget(endpoint, answer.location());
				continue;
			}
			document = parseAnswer(answer.body());
			String fault = document == null ? null : fault(document);
			if (fault != null) {
				throw new ComponentRuntimeException("Soap fault: " + fault);
			}
			if (answer.status() >= 300 || document == null) {
				String text = new String(answer.body(), StandardCharsets.UTF_8).strip();
				throw new ComponentRuntimeException("The service " + endpoint + " answered HTTP " + answer.status()
						+ (answer.location() != null ? " (redirect to " + answer.location() + ")" : "")
						+ (document == null ? " without a SOAP envelope" : "") + (text.isEmpty() ? "" : ": " + StringUtils.abbreviate(text, MAX_ERROR_TEXT)));
			}
		}
		convertTextContentToXML(document, document.getDocumentElement());
		if (descriptor.getXmlInfo()) {
			printAnswer(serialize(document, true));
		}
		return document;
	}

	/**
	 * Where a redirected call goes: the same host only, and never from https to http. The call carries the connection's login
	 * and data, which another address must not get because the service says so (2026-12-19).
	 */
	static String redirectTarget(String endpoint, String location) throws ComponentRuntimeException {
		URI from = URI.create(endpoint);
		URI to;
		try {
			to = from.resolve(location.trim());
		} catch (IllegalArgumentException e) {
			throw new ComponentRuntimeException("The service " + endpoint + " redirects to an invalid address: " + location, e);
		}
		boolean sameHost = from.getHost() != null && from.getHost().equalsIgnoreCase(to.getHost());
		boolean downgrade = "https".equalsIgnoreCase(from.getScheme()) && !"https".equalsIgnoreCase(to.getScheme());
		if (!sameHost || downgrade) {
			throw new ComponentRuntimeException("The service " + endpoint + " redirects to " + to
					+ ". The call is not sent there, since it carries the connection's login and data; set the connection to that address if it is the right one.");
		}
		return to.toString();
	}

	private record Answer(int status, byte[] body, String location) {
	}

	private Answer post(String endpoint, byte[] payload, boolean soap12, String username, String password) throws ComponentRuntimeException {
		try {
			URLConnection plain = URI.create(endpoint).toURL().openConnection();
			if (!(SSLUtil.apply(plain, ssl) instanceof HttpURLConnection connection)) {
				throw new ComponentRuntimeException("The service address " + endpoint + " is not an HTTP(S) address.");
			}
			connection.setRequestMethod("POST");
			connection.setDoOutput(true);
			connection.setInstanceFollowRedirects(false);
			Integer timeout = descriptor.getTimeout();
			if (timeout != null && timeout > 0) {
				connection.setConnectTimeout(timeout * 1000);
				connection.setReadTimeout(timeout * 1000);
			}
			if (soap12) {
				connection.setRequestProperty("Content-Type", "application/soap+xml; charset=UTF-8; action=\"" + soapAction() + "\"");
			} else {
				connection.setRequestProperty("Content-Type", "text/xml; charset=UTF-8");
				connection.setRequestProperty("SOAPAction", "\"" + soapAction() + "\"");
			}
			connection.setRequestProperty("Accept", soap12 ? "application/soap+xml, text/xml" : "text/xml, application/soap+xml");
			if (StringUtils.isNotEmpty(username)) {
				String credentials = username + ":" + (password == null ? "" : password);
				connection.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
			}
			connection.setFixedLengthStreamingMode(payload.length);
			try (OutputStream out = connection.getOutputStream()) {
				out.write(payload);
			}
			int status = connection.getResponseCode();
			byte[] body;
			try (InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
				body = in == null ? new byte[0] : in.readAllBytes();
			}
			String location = status >= 300 && status < 400 ? connection.getHeaderField("Location") : null;
			return new Answer(status, body, location);
		} catch (IOException e) {
			throw new ComponentRuntimeException("Calling the service " + endpoint + " failed: " + Errors.describe(e), e);
		}
	}

	/** The answer as a document if it is a SOAP envelope, else null. */
	private static Document parseAnswer(byte[] answer) {
		if (answer.length == 0) {
			return null;
		}
		try {
			Document document = newBuilder().parse(new ByteArrayInputStream(answer));
			Element root = document.getDocumentElement();
			boolean envelope = "Envelope".equals(root.getLocalName())
					&& (ENVELOPE_11.equals(root.getNamespaceURI()) || ENVELOPE_12.equals(root.getNamespaceURI()));
			return envelope ? document : null;
		} catch (Exception e) {
			return null;
		}
	}

	/** "code: text" of a SOAP fault in the body, or null. */
	static String fault(Document envelope) {
		String ns = envelope.getDocumentElement().getNamespaceURI();
		Element body = first(envelope.getDocumentElement(), ns, "Body");
		Element fault = body == null ? null : first(body, ns, "Fault");
		if (fault == null) {
			return null;
		}
		String code;
		String text;
		if (ENVELOPE_12.equals(ns)) {
			Element c = first(fault, ns, "Code");
			Element v = c == null ? null : first(c, ns, "Value");
			Element r = first(fault, ns, "Reason");
			Element t = r == null ? null : first(r, ns, "Text");
			code = v == null ? "" : v.getTextContent().strip();
			text = t == null ? "" : t.getTextContent().strip();
		} else {
			Element c = first(fault, null, "faultcode");
			Element s = first(fault, null, "faultstring");
			code = c == null ? "" : c.getTextContent().strip();
			text = s == null ? "" : s.getTextContent().strip();
		}
		return code.isEmpty() ? text : code + ": " + text;
	}

	private static Element first(Element parent, String ns, String localName) {
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof Element e && localName.equals(e.getLocalName()) && (ns == null || ns.equals(e.getNamespaceURI()))) {
				return e;
			}
		}
		return null;
	}

	private static String serialize(Document document, boolean indent) throws ComponentRuntimeException {
		try {
			Transformer transformer = TransformerFactory.newInstance().newTransformer();
			transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
			if (indent) {
				transformer.setOutputProperty(OutputKeys.INDENT, "yes");
			}
			StringWriter writer = new StringWriter();
			transformer.transform(new DOMSource(document), new StreamResult(writer));
			return writer.toString();
		} catch (TransformerException e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	private static void printAnswer(String xml) {
		int block = 800;
		log.info("Starting printing Webservice output.");
		for (int start = 0, part = 1; start < xml.length(); start += block, part++) {
			log.info("Webservice output part" + part + ":\n" + xml.substring(start, Math.min(xml.length(), start + block)));
		}
		log.info("Finished printing Webservice output.");
	}

	private static DocumentBuilder newBuilder() {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setExpandEntityReferences(false);
			DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler()); // errors are thrown, not printed
			return builder;
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static Document loadXMLFromString(String xml) {
		try {
			return newBuilder().parse(new InputSource(new StringReader(xml)));
		} catch (Exception e) {
			return null;
		}
	}

	/** Text content that is itself escaped XML (a common pattern of older services) becomes elements. */
	private static void convertTextContentToXML(Document document, Element element) {
		NodeList children = element.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			Node child = children.item(i);
			if (child instanceof Element) {
				convertTextContentToXML(document, (Element) child);
			}
			if (child instanceof Text) {
				String content = child.getTextContent();
				if (!StringUtils.isEmpty(content)) {
					String decodedContent = StringEscapeUtils.unescapeXml(content);
					Document inlineDocument = loadXMLFromString(decodedContent);
					if (inlineDocument != null) {
						Node importedNode = document.adoptNode(inlineDocument.getDocumentElement());
						element.appendChild(importedNode);
						element.removeChild(child);
					}
				}
			}
		}
	}

}
