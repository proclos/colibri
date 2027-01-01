package com.proclos.etl.components.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.components.connection.GA4Client.Answer;

class GA4ClientTest {

	/** Answers in order, records the requests. */
	static class Stub implements GA4Client.Transport {
		final Deque<Answer> answers = new ArrayDeque<>();
		final List<String> requests = new ArrayList<>();

		Stub answer(int status, String body) {
			answers.add(new Answer(status, body));
			return this;
		}

		@Override
		public Answer send(String method, URI uri, String body, String token) {
			requests.add(method + " " + uri + (body == null ? "" : " " + body) + " token=" + token);
			return answers.removeFirst();
		}
	}

	static GA4Client client(Stub stub, List<Long> waits) {
		GA4Client c = new GA4Client(() -> "T", stub);
		c.sleeper = waits::add;
		return c;
	}

	@Test
	void runReportPostsToTheProperty() throws Exception {
		Stub stub = new Stub().answer(200, "{\"rowCount\": 0}");
		client(stub, new ArrayList<>()).runReport("123", JsonNodeFactory.instance.objectNode().put("limit", 5));
		assertEquals("POST https://analyticsdata.googleapis.com/v1beta/properties/123:runReport {\"limit\":5} token=T", stub.requests.get(0));
	}

	@Test
	void metadataWithoutPropertyIsTheCommonList() throws Exception {
		Stub stub = new Stub().answer(200, "{}").answer(200, "{}");
		GA4Client c = client(stub, new ArrayList<>());
		c.metadata(null);
		c.metadata("properties/42");
		assertEquals("GET https://analyticsdata.googleapis.com/v1beta/properties/0/metadata token=T", stub.requests.get(0));
		assertEquals("GET https://analyticsdata.googleapis.com/v1beta/properties/42/metadata token=T", stub.requests.get(1));
	}

	@Test
	void aPropertyIsDigits() {
		assertThrows(ComponentRuntimeException.class, () -> GA4Client.propertyName("UA-12345-1"));
	}

	@Test
	void quotaAndServerErrorsAreRetried() throws Exception {
		Stub stub = new Stub().answer(429, "{}").answer(503, "{}").answer(200, "{\"rowCount\": 1}");
		List<Long> waits = new ArrayList<>();
		assertEquals(1, client(stub, waits).runReport("1", JsonNodeFactory.instance.objectNode()).path("rowCount").asInt());
		assertEquals(2, waits.size());
		assertTrue(waits.get(0) >= 1000 && waits.get(0) < 2000, waits.toString());
		assertTrue(waits.get(1) >= 2000 && waits.get(1) < 3000, waits.toString());
	}

	@Test
	void retriesEnd() {
		Stub stub = new Stub();
		for (int i = 0; i <= GA4Client.MAX_RETRIES; i++) {
			stub.answer(503, "{\"error\": {\"code\": 503, \"message\": \"The service is currently unavailable.\", \"status\": \"UNAVAILABLE\"}}");
		}
		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class,
				() -> client(stub, new ArrayList<>()).runReport("1", JsonNodeFactory.instance.objectNode()));
		assertEquals("Google Analytics: The service is currently unavailable. (503 UNAVAILABLE)", e.getMessage());
	}

	@Test
	void aMissingAccessNamesTheProperty() {
		Stub stub = new Stub().answer(403,
				"{\"error\": {\"code\": 403, \"message\": \"User does not have sufficient permissions for this property.\", \"status\": \"PERMISSION_DENIED\"}}");
		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class,
				() -> client(stub, new ArrayList<>()).runReport("77", JsonNodeFactory.instance.objectNode()));
		assertEquals("Google Analytics: User does not have sufficient permissions for this property. (403 PERMISSION_DENIED)."
				+ " The account of the key needs at least Viewer access to the GA4 property 77", e.getMessage());
	}

	@Test
	void onlyGoogleKeyFiles() {
		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class, () -> GA4Client.credentials("{\"type\": \"external_account\"}"));
		assertTrue(e.getMessage().contains("service_account or authorized_user"), e.getMessage());
		assertThrows(ComponentRuntimeException.class, () -> GA4Client.credentials("not json"));
		assertThrows(ComponentRuntimeException.class, () -> GA4Client.credentials(""));
	}

	@Test
	void aPersonsLoginIsAccepted() throws Exception {
		// as gcloud auth application-default login writes it; no network until a token is asked for
		GA4Client.credentials("{\"type\": \"authorized_user\", \"client_id\": \"c\", \"client_secret\": \"s\", \"refresh_token\": \"r\"}");
	}
}
