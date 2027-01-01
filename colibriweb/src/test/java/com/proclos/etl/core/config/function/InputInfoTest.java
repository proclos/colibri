package com.proclos.etl.core.config.function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.List;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

/** The inputs of a Java function: without a target an input is the method's, as the XSD says (target="method"). */
class InputInfoTest {

	private static Element input(String nameref, String target) {
		Element e = new Element("input").setAttribute("nameref", nameref);
		return target == null ? e : e.setAttribute("target", target);
	}

	@Test
	void anInputWithoutTargetIsTheMethods() throws Exception {
		List<Element> inputs = List.of(input("Name", null), input("Locale", "class"), input("Code", "method"));
		assertArrayEquals(new String[] { "Locale" }, new InputInfo(inputs, "class").getInputNames());
		assertArrayEquals(new String[] { "Name", "Code" }, new InputInfo(inputs, "method").getInputNames());
	}
}
