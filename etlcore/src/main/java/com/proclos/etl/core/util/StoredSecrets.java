/*
 * Copyright (C) 2026 proclos flexco
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */
package com.proclos.etl.core.util;

import java.util.Set;

import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

/**
 * The secrets in a component's XML: {@code password} and {@code clientSecret}, the elements whose schema type has the
 * attribute {@code encrypted}. They are never stored in plain text: {@link #protect} runs whenever a component is saved,
 * from wherever the XML comes (editor, APIs, project import).
 */
public final class StoredSecrets {

	private static final Set<String> NAMES = Set.of("password", "clientSecret");

	private StoredSecrets() {
	}

	/** Whether an element of this name holds a secret. */
	public static boolean isSecret(String elementName) {
		return NAMES.contains(elementName);
	}

	/** Whether a secret's text names a variable (<code>${GA_KEY}</code>) and so holds no secret itself. */
	public static boolean isReference(String text) {
		return text != null && text.contains("${");
	}

	/** The XML with every secret that is still in plain text encrypted; the same string if there is none. */
	public static String protect(String xml) {
		if (xml == null || NAMES.stream().noneMatch(n -> xml.contains("<" + n))) {
			return xml;
		}
		Element root;
		try {
			root = XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			return xml; // not well-formed: refused on save
		}
		return protect(root) ? new XMLOutputter(Format.getRawFormat().setOmitDeclaration(true).setLineSeparator("\n")).outputString(root) : xml;
	}

	private static boolean protect(Element element) {
		boolean changed = false;
		if (element.getChildren().isEmpty() && isSecret(element.getName()) && !"true".equalsIgnoreCase(element.getAttributeValue("encrypted"))
				&& !element.getTextTrim().isEmpty() && !isReference(element.getText())) {
			element.setText(EncryptionUtil.encrypt(element.getTextTrim())); // trimmed, as a plain one is read
			element.setAttribute("encrypted", "true");
			changed = true;
		}
		for (Element child : element.getChildren()) {
			changed |= protect(child);
		}
		return changed;
	}
}
