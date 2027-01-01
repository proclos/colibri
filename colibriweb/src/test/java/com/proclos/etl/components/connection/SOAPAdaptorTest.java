package com.proclos.etl.components.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import com.proclos.etl.components.config.connection.ServiceDescriptor;
import com.proclos.etl.core.component.ComponentRuntimeException;

/** The Soap connection's request envelope and fault parsing (plain HTTP, no JAX-WS runtime). */
class SOAPAdaptorTest {

	private static ServiceDescriptor descriptor(String version) {
		ServiceDescriptor d = new ServiceDescriptor();
		d.setTargetNamespace("https://example.com/rates");
		d.setOperationName("GetRate");
		d.setSoapVersion(version);
		ServiceDescriptor.MethodParameter from = d.new MethodParameter();
		from.setName("From");
		from.setValue("EUR");
		ServiceDescriptor.MethodParameter none = d.new MethodParameter();
		none.setName("Date");
		ServiceDescriptor.MethodParameter range = d.new MethodParameter();
		range.setName("Range");
		ServiceDescriptor.MethodParameter days = d.new MethodParameter();
		days.setName("Days");
		days.setValue("7");
		range.setParameters(List.of(days));
		d.setParameter(List.of(from, none, range));
		return d;
	}

	private static String xml(Document d) throws Exception {
		StringWriter w = new StringWriter();
		TransformerFactory.newInstance().newTransformer().transform(new DOMSource(d), new StreamResult(w));
		return w.toString();
	}

	private static Document parse(String xml) throws Exception {
		DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
		f.setNamespaceAware(true);
		return f.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
	}

	@Test
	void buildsASoap11Envelope() throws Exception {
		Document request = new SOAPAdaptor(descriptor(SOAPAdaptor.SOAP_11)).request();
		Element envelope = request.getDocumentElement();
		assertEquals(SOAPAdaptor.ENVELOPE_11, envelope.getNamespaceURI());
		assertEquals(1, envelope.getChildNodes().getLength(), "no empty header: " + xml(request));
		Element method = (Element) envelope.getFirstChild().getFirstChild();
		assertEquals("GetRate", method.getLocalName());
		assertEquals("https://example.com/rates", method.getNamespaceURI());
		String text = xml(request);
		assertTrue(text.contains("<m:From>EUR</m:From>"), text);
		assertTrue(text.contains("xsi:nil=\"true\""), text);
		assertTrue(text.contains("<m:Range><m:Days>7</m:Days></m:Range>"), text);
	}

	@Test
	void buildsASoap12EnvelopeWithHeaderAndLiteralBody() throws Exception {
		ServiceDescriptor d = descriptor(SOAPAdaptor.SOAP_12);
		d.setHeader("<auth xmlns=\"urn:auth\"><token>t</token></auth>");
		d.setBody("<x:Literal xmlns:x=\"urn:x\">1</x:Literal>");
		Document request = new SOAPAdaptor(d).request();
		assertEquals(SOAPAdaptor.ENVELOPE_12, request.getDocumentElement().getNamespaceURI());
		String text = xml(request);
		assertTrue(text.contains("<auth xmlns=\"urn:auth\"><token>t</token></auth>"), text);
		assertTrue(text.contains("<x:Literal xmlns:x=\"urn:x\">1</x:Literal>"), text);
		assertTrue(!text.contains("GetRate"), "the literal body replaces the parameters: " + text);

		d.setBody("<broken>");
		assertThrows(ComponentRuntimeException.class, () -> new SOAPAdaptor(d).request());
	}

	@Test
	void soapActionFromTheWsdlElseNamespaceAndOperation() {
		ServiceDescriptor d = descriptor(SOAPAdaptor.SOAP_11);
		assertEquals("https://example.com/rates/GetRate", new SOAPAdaptor(d).soapAction());
		d.setSoapAction("urn:GetRate");
		assertEquals("urn:GetRate", new SOAPAdaptor(d).soapAction());
	}

	@Test
	void aRedirectStaysOnTheHostAndEncrypted() throws Exception {
		assertEquals("https://example.com/v2", SOAPAdaptor.redirectTarget("http://example.com/rates", "https://example.com/v2"));
		assertEquals("https://example.com/rates/", SOAPAdaptor.redirectTarget("https://example.com/rates", "/rates/"));
		for (String elsewhere : new String[] { "https://other.example.com/rates", "//10.0.0.1/rates", "http://example.com/rates", "file:///etc/passwd" }) {
			assertThrows(ComponentRuntimeException.class, () -> SOAPAdaptor.redirectTarget("https://example.com/rates", elsewhere), elsewhere);
		}
	}

	@Test
	void readsFaults() throws Exception {
		assertEquals("soap:Client: Bad currency", SOAPAdaptor.fault(parse("""
				<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><soap:Fault>
				<faultcode>soap:Client</faultcode><faultstring>Bad currency</faultstring></soap:Fault></soap:Body></soap:Envelope>""")));
		assertEquals("env:Receiver: Down", SOAPAdaptor.fault(parse("""
				<env:Envelope xmlns:env="http://www.w3.org/2003/05/soap-envelope"><env:Body><env:Fault>
				<env:Code><env:Value>env:Receiver</env:Value></env:Code><env:Reason><env:Text xml:lang="en">Down</env:Text></env:Reason>
				</env:Fault></env:Body></env:Envelope>""")));
		assertNull(SOAPAdaptor.fault(parse("""
				<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><r/></soap:Body></soap:Envelope>""")));
	}
}
