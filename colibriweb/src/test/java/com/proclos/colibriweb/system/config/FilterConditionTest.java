package com.proclos.colibriweb.system.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Only conditions of the module configuration are expressions: one made from a stored value (a type, a tenant) is taken as it is. */
class FilterConditionTest {

	@Test
	void aStoredValueIsNeverEvaluated() {
		assertEquals("type = '#{7*7}'", FilterCondition.fromData("type = '#{7*7}'").resolve(s -> "evaluated"));
	}

	@Test
	void aConfiguredConditionIs() {
		assertEquals("creator.id = 5", new FilterCondition("creator.id = #{id}", true).resolve(s -> s.replace("#{id}", "5")));
	}
}
