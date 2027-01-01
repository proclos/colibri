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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;
import com.sun.net.httpserver.HttpServer;

/** The connections Soap and OData, read by the extract Xml, against a small server. */
class WebServicesTest {

	private static final String WSDL = "<definitions xmlns=\"http://schemas.xmlsoap.org/wsdl/\" xmlns:s=\"%1$s\" xmlns:t=\"urn:rates\" targetNamespace=\"urn:rates\">"
			+ "<message name=\"in\"/><message name=\"out\"/><portType name=\"PT\"><operation name=\"GetRates\"><input message=\"t:in\"/><output message=\"t:out\"/></operation></portType>"
			+ "<binding name=\"B\" type=\"t:PT\"><s:binding style=\"document\" transport=\"http://schemas.xmlsoap.org/soap/http\"/><operation name=\"GetRates\"><s:operation soapAction=\"urn:rates#Get\"/><input><s:body use=\"literal\"/></input><output><s:body use=\"literal\"/></output></operation></binding>"
			+ "<service name=\"Rates\"><port name=\"P\" binding=\"t:B\"><s:address location=\"%2$s/soap\"/></port></service></definitions>";
	private static HttpServer server;
	private static String address;
	private static volatile String request;
	private static volatile String headers;

	private static void answer(String path, int status, String type, String body) {
		server.createContext(path, exchange -> {
			if (path.endsWith("/Private") && exchange.getRequestHeaders().getFirst("Authorization") == null) {
				exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"test\"");
				exchange.sendResponseHeaders(401, -1);
				exchange.close();
				return;
			}
			request = path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8) + " " + exchange.getRequestURI();
			headers = "" + exchange.getRequestHeaders().getFirst("SOAPAction") + " " + exchange.getRequestHeaders().getFirst("Content-type") + " " + exchange.getRequestHeaders().getFirst("Authorization");
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", type);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
	}

	private static String envelope(String namespace, String body) {
		return "<e:Envelope xmlns:e=\"" + namespace + "\"><e:Body>" + body + "</e:Body></e:Envelope>";
	}

	@BeforeAll
	static void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		address = "http://127.0.0.1:" + server.getAddress().getPort();
		answer("/wsdl11", 200, "text/xml", WSDL.formatted("http://schemas.xmlsoap.org/wsdl/soap/", address));
		answer("/wsdl12", 200, "text/xml", WSDL.formatted("http://schemas.xmlsoap.org/wsdl/soap12/", address));
		answer("/soap", 200, "text/xml", envelope("http://schemas.xmlsoap.org/soap/envelope/", "<r:Answer xmlns:r=\"urn:rates\"><r:rate code=\"USD\">1.05</r:rate><r:rate code=\"Größe\">&lt;in&gt;&lt;v&gt;7&lt;/v&gt;&lt;/in&gt;</r:rate></r:Answer>"));
		answer("/fault", 500, "text/xml", envelope("http://schemas.xmlsoap.org/soap/envelope/", "<e:Fault><faultcode>e:Client</faultcode><faultstring>No such currency</faultstring></e:Fault>"));
		answer("/page", 200, "text/html", "<html>Wartung</html>");
		String atom = "<feed xmlns=\"http://www.w3.org/2005/Atom\" xmlns:m=\"m\" xmlns:d=\"d\"><entry><content><m:properties><d:ID>1</d:ID><d:Name>Tür</d:Name></m:properties></content></entry><entry><content><m:properties><d:ID>2</d:ID></m:properties></content></entry></feed>";
		answer("/odata/Products", 200, "application/atom+xml;charset=utf-8", atom);
		answer("/odata/Private", 200, "application/atom+xml;charset=utf-8", atom);
		answer("/odata/Json", 200, "application/json", "{}");
		answer("/odata/Missing", 404, "application/xml", "<error>not here</error>");
		server.start();
	}

	@AfterAll
	static void stop() {
		server.stop(0);
	}

	private static TestProject project(String type, String options, String level, String... fields) throws Exception {
		return new TestProject("web-" + System.nanoTime(), "<connection name=\"Service\" type=\"" + type + "\">" + options + "</connection>",
				"<extract name=\"E\" type=\"Xml\"><connection nameref=\"Service\"/><query><level>" + level + "</level><fields><field>" + String.join("</field><field>", fields) + "</field></fields></query></extract>");
	}

	private static TestProject soap(String wsdl, String operation, String options) throws Exception {
		return project("Soap", "<wsdl>" + address + wsdl + "</wsdl><operation>" + operation + "</operation>" + options, "//rate", "@code", ".", "in/v");
	}

	@Test
	void soap() throws Exception {
		String[] rates = { "@code|.|in/v", "USD|1.05|", "Größe|7|7" };
		soap("/wsdl11", "GetRates", "<parameters><parameter name=\"currency\">Tür &amp; &lt;x&gt;</parameter></parameters><user>u</user><password>p</password>").assertRows("extracts.E", rates);
		assertTrue(request.contains("<m:currency>Tür &amp; &lt;x&gt;</m:currency>") && request.contains("GetRates xmlns:m=\"urn:rates\""), request);
		assertEquals("\"urn:rates#Get\" text/xml; charset=UTF-8 Basic dTpw", headers);
		soap("/wsdl12", "GetRates", "<service>Rates</service><port>P</port><bodyXML><![CDATA[<own xmlns=\"urn:o\">1</own>]]></bodyXML>").assertRows("extracts.E", rates);
		assertTrue(request.contains("<own xmlns=\"urn:o\">1</own>") && headers.contains("application/soap+xml") && headers.contains("action=\"urn:rates#Get\""), request + headers);
	}

	@Test
	void soapFailures() throws Exception {
		assertTrue(soap("/wsdl11", "Nope", "").fails("extracts.E").contains("the port has [GetRates]"));
		assertTrue(soap("/wsdl11", "GetRates", "<service>Other</service>").fails("extracts.E").contains("the WSDL has [Rates]"));
		assertTrue(soap("/wsdl11", "GetRates", "<url>" + address + "/fault</url>").fails("extracts.E").contains("No such currency"));
		assertTrue(soap("/wsdl11", "GetRates", "<url>" + address + "/page</url>").fails("extracts.E").contains("without a SOAP envelope"));
		assertTrue(soap("/nowhere", "GetRates", "").fails("extracts.E").contains("wsdl"));
	}

	private static TestProject odata(String operation, String options) throws Exception {
		return project("OData", "<service>" + address + "/odata/</service><operation>" + operation + "</operation>" + options, "//entry", "content/properties/ID", "content/properties/Name");
	}

	@Test
	void odata() throws Exception {
		String[] products = { "content/properties/ID|content/properties/Name", "1|Tür", "2|" };
		odata("Products?$filter=Price gt 10", "").assertRows("extracts.E", products);
		assertTrue(request.endsWith("/odata/Products?$filter=Price%20gt%2010"), request);
		odata("Private", "<user>u</user><password>p</password>").assertRows("extracts.E", products);
		assertTrue(headers.endsWith("Basic dTpw"), headers);
		assertTrue(odata("Json", "").fails("extracts.E").contains("answered in JSON"));
		String missing = odata("Missing", "").fails("extracts.E");
		assertTrue(missing.contains("404"), missing);
	}
}
