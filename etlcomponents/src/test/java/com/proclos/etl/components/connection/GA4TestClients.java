package com.proclos.etl.components.connection;

import java.util.Deque;
import java.util.List;

/** GA4 clients for tests of other packages: answers in order, the requests recorded. */
public final class GA4TestClients {

	private GA4TestClients() {
	}

	public static GA4Client answering(Deque<String> answers, List<String> requests) {
		return new GA4Client(() -> "T", (method, uri, body, token) -> {
			requests.add(method + " " + uri + " " + body);
			return new GA4Client.Answer(200, answers.removeFirst());
		});
	}
}
