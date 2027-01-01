package com.proclos.etl.components.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.xml.namespace.QName;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Soap connection's WSDL reader (replaces wsdl4j). */
class WsdlDefinitionTest {

	private static final String NS = "urn:example:currency";

	/** Services and ports; the binding and port type live in an imported document. */
	private static final String MAIN = """
			<?xml version="1.0" encoding="UTF-8"?>
			<wsdl:definitions xmlns:wsdl="http://schemas.xmlsoap.org/wsdl/" xmlns:soap="http://schemas.xmlsoap.org/wsdl/soap/"
			    xmlns:soap12="http://schemas.xmlsoap.org/wsdl/soap12/" xmlns:c="urn:example:currency" targetNamespace="urn:example:currency">
			  <wsdl:import namespace="urn:example:currency" location="parts/bindings.wsdl"/>
			  <wsdl:service name="CurrencyService">
			    <wsdl:port name="Http" binding="c:HttpBinding"><other:address xmlns:other="urn:other" location="http://x"/></wsdl:port>
			    <wsdl:port name="Soap12" binding="c:Soap12Binding"><soap12:address location="https://example.com/soap12"/></wsdl:port>
			    <wsdl:port name="Soap11" binding="c:Soap11Binding"><soap:address location="https://example.com/soap11"/></wsdl:port>
			  </wsdl:service>
			  <wsdl:service name="Other"/>
			</wsdl:definitions>
			""";

	private static final String BINDINGS = """
			<?xml version="1.0" encoding="UTF-8"?>
			<definitions xmlns="http://schemas.xmlsoap.org/wsdl/" xmlns:t="urn:example:currency" targetNamespace="urn:example:currency">
			  <portType name="RatesPort"><operation name="GetRates"/><operation name="GetCurrencies"/></portType>
			  <binding name="Soap11Binding" type="t:RatesPort"/>
			  <binding name="Soap12Binding" type="t:RatesPort"/>
			</definitions>
			""";

	@Test
	void readsServicesPortsAndOperationsThroughImports(@TempDir Path dir) throws IOException {
		Path main = dir.resolve("currency.wsdl");
		Files.writeString(main, MAIN.strip());
		Files.createDirectories(dir.resolve("parts"));
		Files.writeString(dir.resolve("parts/bindings.wsdl"), BINDINGS.strip());

		WsdlDefinition wsdl = WsdlDefinition.read(main.toUri().toString());
		assertEquals(NS, wsdl.getTargetNamespace());
		assertEquals(List.of(new QName(NS, "CurrencyService"), new QName(NS, "Other")), List.copyOf(wsdl.getServices().keySet()));

		WsdlDefinition.Service service = wsdl.getService(new QName(NS, "CurrencyService"));
		assertEquals(List.of("Http", "Soap12", "Soap11"), List.copyOf(service.ports().keySet()));
		WsdlDefinition.Port soap11 = service.ports().get("Soap11");
		assertEquals(new QName(NS, "Soap11Binding"), soap11.binding());
		assertTrue(soap11.extensionNamespaces().contains(WsdlDefinition.SOAP11_NS));
		assertEquals("https://example.com/soap11", soap11.address());
		assertEquals("https://example.com/soap12", service.ports().get("Soap12").address());
		assertTrue(service.ports().get("Soap12").extensionNamespaces().contains(WsdlDefinition.SOAP12_NS));
		assertNull(service.ports().get("Http").address(), "only SOAP addresses count");

		assertEquals(List.of("GetRates", "GetCurrencies"), wsdl.getOperations(soap11));
		assertEquals(List.of(), wsdl.getOperations(service.ports().get("Http")), "binding not defined");
	}

	@Test
	void readsAPlainFilePath(@TempDir Path dir) throws IOException {
		Path main = dir.resolve("currency.wsdl");
		Files.writeString(main, MAIN.strip().replace("<wsdl:import namespace=\"urn:example:currency\" location=\"parts/bindings.wsdl\"/>", ""));
		assertEquals(NS, WsdlDefinition.read(main.toString()).getTargetNamespace());
	}

	@Test
	void refusesOtherDocuments(@TempDir Path dir) throws IOException {
		Path html = dir.resolve("page.xml");
		Files.writeString(html, "<html><body>not a WSDL</body></html>");
		IOException e = assertThrows(IOException.class, () -> WsdlDefinition.read(html.toString()));
		assertTrue(e.getMessage().contains("not a WSDL 1.1 document"), e.getMessage());

		Path doctype = dir.resolve("doctype.wsdl");
		Files.writeString(doctype, "<!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><d>&x;</d>");
		assertThrows(IOException.class, () -> WsdlDefinition.read(doctype.toString()));

		assertThrows(IOException.class, () -> WsdlDefinition.read(dir.resolve("missing.wsdl").toString()));
	}
}
