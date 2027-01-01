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

package com.proclos.etl.core.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Properties;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.commons.codec.binary.Base64InputStream;
import org.apache.commons.codec.binary.Base64OutputStream;
import org.apache.commons.io.IOUtils;
import org.jdom2.CDATA;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.Text;
import org.jdom2.input.SAXBuilder;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.etl.core.component.ComponentRuntimeException;

public class XMLUtil {

	public static String jdomToString(Element element, Format format) throws IOException {
		Element root = element.clone();
		StringWriter writer = new StringWriter();
		Document document = new Document();
		document.setRootElement(root);
		XMLOutputter outputter = new XMLOutputter(format);
		outputter.output(document, writer);
		return writer.toString();
	}

	public static String jdomToString(Element element) throws IOException {
		return jdomToString(element, Format.getPrettyFormat());
	}

	/**
	 * Text to store as CDATA. A text with "]]>" (a script's {@code a[b[0]]>5}) can't be one: it comes as escaped text,
	 * which reads the same.
	 */
	public static Text cdata(String text) {
		return text != null && text.contains("]]>") ? new Text(text) : new CDATA(text);
	}

	public static String w3cDocumentToString(org.w3c.dom.Document doc) throws ComponentRuntimeException {

		try {
			DOMSource domSource = new DOMSource(doc);
			StringWriter writer = new StringWriter();
			StreamResult result = new StreamResult(writer);
			TransformerFactory tf = TransformerFactory.newInstance();
			Transformer transformer = tf.newTransformer();
			transformer.transform(domSource, result);
			return writer.toString();
		} catch (TransformerException e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	/**
	 * compare the 2 elements if they result in the same string then, they are equal.
	 * 
	 * @param element1
	 * @param element2
	 * @return
	 * @throws IOException
	 */
	public static boolean compare(Element element1, Element element2) throws IOException {
		if (jdomToString(element1).equals(jdomToString(element2))) {
			return true;
		}

		return false;
	}

	public static String compress(String data) throws IOException {
		try (ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length())) {
			Base64OutputStream b64 = new Base64OutputStream(bos);
			GZIPOutputStream gzip = new GZIPOutputStream(b64);
			gzip.write(data.getBytes());
			gzip.finish();
			gzip.close();
			String compressed = bos.toString(java.nio.charset.StandardCharsets.UTF_8.toString());
			return compressed;
		}
	}

	public static String decompress(String compressed) throws IOException {
		try (Base64InputStream bis = new Base64InputStream(new ByteArrayInputStream(compressed.getBytes()))) {
			GZIPInputStream gis = new GZIPInputStream(bis);
			byte[] bytes = IOUtils.toByteArray(gis);
			return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
		}
	}

	public static byte[] compressBinary(String data) throws IOException {
		try (ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length())) {
			GZIPOutputStream gzip = new GZIPOutputStream(bos);
			gzip.write(data.getBytes());
			gzip.finish();
			gzip.close();
			return bos.toByteArray();
		}
	}

	/** What an uploaded file may unpack to at most ({@link #decompressUpload}): far more than any backup, far less than the heap. */
	public static final long UPLOAD_LIMIT = 512L * 1024 * 1024;

	/**
	 * A gzip-compressed upload (an import, a backup to restore) as text, at most {@link #UPLOAD_LIMIT} bytes
	 * unpacked: a few megabytes can unpack to more than the server's memory.
	 */
	public static String decompressUpload(byte[] compressed) throws IOException {
		return decompressBinary(compressed, UPLOAD_LIMIT);
	}

	/** Like {@link #decompressBinary(byte[])}, failing once the unpacked bytes exceed {@code limit}. */
	public static String decompressBinary(byte[] compressed, long limit) throws IOException {
		try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed)); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			byte[] buffer = new byte[64 * 1024];
			long total = 0;
			for (int n; (n = gis.read(buffer)) > 0;) {
				total += n;
				if (total > limit) {
					throw new IOException("The file unpacks to more than " + limit / (1024 * 1024) + " MB");
				}
				out.write(buffer, 0, n);
			}
			return out.toString(java.nio.charset.StandardCharsets.UTF_8);
		}
	}

	public static String decompressBinary(byte[] compressed) throws IOException {
		try (ByteArrayInputStream bis = new ByteArrayInputStream(compressed)) {
			GZIPInputStream gis = new GZIPInputStream(bis);
			byte[] bytes = IOUtils.toByteArray(gis);
			return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
		}
	}

	/**
	 * A parser for colibri's own XML (components, layouts, project and user files). Such XML has no DOCTYPE, and one is
	 * refused: its entities could read files of the server or call other hosts, and the XML comes from users too.
	 */
	public static SAXBuilder saxBuilder() {
		SAXBuilder builder = new SAXBuilder();
		builder.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		builder.setExpandEntities(false);
		return builder;
	}

	/**
	 * A parser factory for XML data that an extract reads: files, downloads and answers of services. Such data may have a
	 * DOCTYPE, but the parser reads nothing it names: an external DTD is ignored, an external entity in the data fails the read.
	 */
	public static DocumentBuilderFactory dataDocumentFactory() throws ParserConfigurationException {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		return factory;
	}

	/** A path below another one: {@code /a/b} and {@code c} or {@code /c} are {@code /a/b/c}. */
	public static String joinPath(String root, String path) {
		return root + (path.isEmpty() || path.startsWith("/") || root.endsWith("/") ? "" : "/") + path;
	}

	public static Element stringTojdom(String xmlString) throws IOException, JDOMException {
		Document doc = saxBuilder().build(new StringReader(xmlString));
		return doc.getRootElement().detach();
	}

	public static String xmlEncodeString(String orig) {
		if (orig == null) {
			return "";
		}

		char[] chars = orig.toCharArray();

		StringBuffer strBuf = new StringBuffer();
		for (int i = 0; i < chars.length; i++) {
			switch (chars[i]) {
			case '&':
				strBuf.append("&amp;");
				break;
			case '\"':
				strBuf.append("&quot;");
				break;
			case '\'':
				strBuf.append("&apos;");
				break;
			case '<':
				strBuf.append("&lt;");
				break;
			case '>':
				strBuf.append("&gt;");
				break;
			case '\n': // Line Feed is OK
			case '\r': // Carriage Return is OK
			case '\t': // Tab is OK
				// These characters are specifically OK, as exceptions to
				// the general rule below:
				strBuf.append(chars[i]);
				break;
			default:
				if (((chars[i] >= 0x20) && (chars[i] <= 0xD7FF)) || ((chars[i] >= 0xE000) && (chars[i] <= 0xFFFD))) {
					strBuf.append(chars[i]);
				} else if (Character.isHighSurrogate(chars[i]) && i + 1 < chars.length && Character.isLowSurrogate(chars[i + 1])) {
					strBuf.append(chars[i]).append(chars[++i]); // a character beyond the basic plane, such as an emoji
				}
				// For chars outside these ranges (such as controlchars),
				// do nothing; it's not legal XML to print these chars,
				// even escaped
			}
		}

		return strBuf.toString();
	}

	public static String parseEncryptedElement(Element passwordElement) {
		String password = "";
		if (passwordElement != null) {
			password = passwordElement.getTextTrim();
			if (passwordElement.getAttributeValue("encrypted", "false").equalsIgnoreCase("true")) {
				return EncryptionUtil.decrypt(password);
			}
		}
		return password;
	}

	public static Properties parseProperties(List<Element> parameters) {
		Properties properties = new Properties();
		for (int j = 0; j < parameters.size(); j++) {
			Element parameter = parameters.get(j);
			if (parameter.getName().equals("variable") && parameter.getChild("default") != null) {
				Element defaultElement = parameter.getChild("default");
				String defaultValue = XMLUtil.parseEncryptedElement(defaultElement);
				properties.put((defaultElement.getAttributeValue("encrypted", "false").equals("true") ? NamingUtil.hiddenInternalPrefix() : "")
						+ parameter.getAttributeValue("name"), defaultValue);
			} else {
				properties.put(parameter.getAttributeValue("name"), parameter.getTextTrim());
			}
		}
		return properties;
	}

	public static SAXParserFactory getSAXFactory() {
		return SAXParserFactory.newInstance(); // org.apache.xerces.jaxp.SAXParserFactoryImpl.newInstance()
	}

}
