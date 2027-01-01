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
package com.proclos.etl.components.connection;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * The parts of a WSDL 1.1 document the Soap connection needs: the target namespace, the services with their ports
 * (binding, address, the namespaces of the port's extension elements, which tell SOAP 1.1 from 1.2), the bindings'
 * port types and the port types' operations, the bindings' SOAP actions. Follows {@code wsdl:import}; services are those of the document read,
 * bindings and port types those of the document and its imports. Replaces wsdl4j (CPL 1.0, not GPL-compatible).
 */
public final class WsdlDefinition {

	public static final String WSDL_NS = "http://schemas.xmlsoap.org/wsdl/";
	public static final String SOAP11_NS = "http://schemas.xmlsoap.org/wsdl/soap/";
	public static final String SOAP12_NS = "http://schemas.xmlsoap.org/wsdl/soap12/";
	private static final int MAX_IMPORTS = 50;

	/** A port of a service: its binding, the namespaces of its extension elements and its SOAP address, if any. */
	public record Port(String name, QName binding, Set<String> extensionNamespaces, String address) {
	}

	/** A service and its ports, in document order. */
	public record Service(QName name, Map<String, Port> ports) {
	}

	private final String targetNamespace;
	private final Map<QName, Service> services = new LinkedHashMap<>();
	private final Map<QName, QName> bindings = new LinkedHashMap<>();
	private final Map<QName, Map<String, String>> soapActions = new LinkedHashMap<>();
	private final Map<QName, List<String>> portTypes = new LinkedHashMap<>();

	private final SSLModes ssl;

	private WsdlDefinition(String targetNamespace, SSLModes ssl) {
		this.targetNamespace = targetNamespace;
		this.ssl = ssl;
	}

	/** Reads the WSDL at a URL or a file path, with its imports; https checked by the JVM's defaults. */
	public static WsdlDefinition read(String location) throws IOException {
		return read(location, SSLModes.verify);
	}

	/** Reads the WSDL at a URL or a file path, with its imports, https by the connection's {@code ssl} mode. */
	public static WsdlDefinition read(String location, SSLModes ssl) throws IOException {
		URI uri = toUri(location);
		Element root = parse(uri, ssl);
		WsdlDefinition definition = new WsdlDefinition(root.getAttribute("targetNamespace"), ssl);
		definition.readServices(root);
		Set<URI> seen = new HashSet<>();
		definition.readTypes(root, uri, seen);
		return definition;
	}

	public String getTargetNamespace() {
		return targetNamespace;
	}

	/** The document's services, in document order. */
	public Map<QName, Service> getServices() {
		return Collections.unmodifiableMap(services);
	}

	public Service getService(QName name) {
		return services.get(name);
	}

	/** The operation names of the port's binding's port type; empty when the binding or port type is not found. */
	public List<String> getOperations(Port port) {
		QName portType = bindings.get(port.binding());
		List<String> operations = portType == null ? null : portTypes.get(portType);
		return operations == null ? List.of() : Collections.unmodifiableList(operations);
	}

	/** The operation's {@code soapAction} in the port's binding ({@code soap:operation}/{@code soap12:operation}), or null. */
	public String getSoapAction(Port port, String operation) {
		Map<String, String> actions = soapActions.get(port.binding());
		return actions == null ? null : actions.get(operation);
	}

	private void readServices(Element root) {
		for (Element service : children(root, "service")) {
			Map<String, Port> ports = new LinkedHashMap<>();
			for (Element port : children(service, "port")) {
				Set<String> namespaces = new LinkedHashSet<>();
				String address = null;
				for (Node n = port.getFirstChild(); n != null; n = n.getNextSibling()) {
					if (n instanceof Element e && e.getNamespaceURI() != null && !WSDL_NS.equals(e.getNamespaceURI())) {
						namespaces.add(e.getNamespaceURI());
						boolean soap = SOAP11_NS.equals(e.getNamespaceURI()) || SOAP12_NS.equals(e.getNamespaceURI());
						if (address == null && soap && "address".equals(e.getLocalName()) && e.hasAttribute("location")) {
							address = e.getAttribute("location");
						}
					}
				}
				String name = port.getAttribute("name");
				ports.put(name, new Port(name, qname(port, port.getAttribute("binding")), namespaces, address));
			}
			QName name = new QName(targetNamespace, service.getAttribute("name"));
			services.put(name, new Service(name, ports));
		}
	}

	private void readTypes(Element root, URI base, Set<URI> seen) throws IOException {
		readBindingsAndPortTypes(root);
		for (Element imported : children(root, "import")) {
			String location = imported.getAttribute("location");
			if (location.isEmpty()) {
				continue;
			}
			URI uri = base.resolve(location.trim());
			if (!seen.add(uri)) {
				continue;
			}
			if (seen.size() > MAX_IMPORTS) {
				throw new IOException("more than " + MAX_IMPORTS + " imported WSDL documents");
			}
			Element importedRoot = parse(uri, ssl);
			if (WSDL_NS.equals(importedRoot.getNamespaceURI()) && "definitions".equals(importedRoot.getLocalName())) {
				readTypes(importedRoot, uri, seen);
			}
		}
	}

	private void readBindingsAndPortTypes(Element root) {
		String namespace = root.getAttribute("targetNamespace");
		for (Element binding : children(root, "binding")) {
			QName name = new QName(namespace, binding.getAttribute("name"));
			bindings.putIfAbsent(name, qname(binding, binding.getAttribute("type")));
			Map<String, String> actions = new LinkedHashMap<>();
			for (Element operation : children(binding, "operation")) {
				for (Node n = operation.getFirstChild(); n != null; n = n.getNextSibling()) {
					if (n instanceof Element e && "operation".equals(e.getLocalName()) && e.hasAttribute("soapAction")
							&& (SOAP11_NS.equals(e.getNamespaceURI()) || SOAP12_NS.equals(e.getNamespaceURI()))) {
						actions.put(operation.getAttribute("name"), e.getAttribute("soapAction"));
					}
				}
			}
			soapActions.putIfAbsent(name, actions);
		}
		for (Element portType : children(root, "portType")) {
			List<String> operations = new ArrayList<>();
			for (Element operation : children(portType, "operation")) {
				operations.add(operation.getAttribute("name"));
			}
			portTypes.putIfAbsent(new QName(namespace, portType.getAttribute("name")), operations);
		}
	}

	private static List<Element> children(Element parent, String localName) {
		List<Element> result = new ArrayList<>();
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof Element e && WSDL_NS.equals(e.getNamespaceURI()) && localName.equals(e.getLocalName())) {
				result.add(e);
			}
		}
		return result;
	}

	/** A prefixed name ("tns:Foo") resolved against the namespaces in scope of the element. */
	private static QName qname(Element context, String prefixed) {
		String value = prefixed.trim();
		int colon = value.indexOf(':');
		String prefix = colon < 0 ? null : value.substring(0, colon);
		String namespace = context.lookupNamespaceURI(prefix);
		return new QName(namespace == null ? "" : namespace, value.substring(colon + 1));
	}

	private static URI toUri(String location) throws IOException {
		String value = location == null ? "" : location.trim();
		if (value.isEmpty()) {
			throw new IOException("no WSDL location");
		}
		try {
			URI uri = new URI(value);
			if (uri.getScheme() != null && uri.getScheme().length() > 1) {
				return uri;
			}
		} catch (URISyntaxException e) {
			// a file path
		}
		return Path.of(value).toAbsolutePath().toUri();
	}

	private static Element parse(URI uri, SSLModes ssl) throws IOException {
		try (InputStream in = SSLUtil.apply(uri.toURL().openConnection(), ssl).getInputStream()) {
			Document document = builder().parse(in, uri.toString());
			Element root = document.getDocumentElement();
			if (!WSDL_NS.equals(root.getNamespaceURI()) || !"definitions".equals(root.getLocalName())) {
				throw new IOException(uri + " is not a WSDL 1.1 document (root element " + root.getNodeName() + ")");
			}
			return root;
		} catch (SAXException e) {
			if (String.valueOf(e.getMessage()).contains("DOCTYPE")) {
				throw new IOException(uri + " is not a WSDL 1.1 document (it has a DOCTYPE: a web page?)", e);
			}
			throw new IOException(uri + ": " + e.getMessage(), e);
		}
	}

	private static DocumentBuilder builder() throws IOException {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setExpandEntityReferences(false);
			DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler()); // errors are thrown, not printed
			return builder;
		} catch (ParserConfigurationException e) {
			throw new IOException(e);
		}
	}
}
