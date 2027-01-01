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

package com.proclos.colibriweb.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Message queues with real brokers in throwaway containers: rows go into a queue and come back out of it, for RabbitMQ over
 * TLS (as the installations use it, with and without declaring the queue) and ActiveMQ (OpenWire and AMQP, also over TLS).
 */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationMqTest {

	private static final String RABBIT_IMAGE = "docker.io/library/rabbitmq:4-alpine";
	private static final String ACTIVEMQ_IMAGE = "docker.io/apache/activemq-classic:6.2.0";
	private static final String[] ROWS = { "id|name|amount", "1|Müller; & Söhne|10.5", "2|The \"B\" Company|20", "3|x|0" };
	private static final List<String> EXPECTED = List.of("1|Müller; & Söhne|10.5", "2|The \"B\" Company|20", "3|x|0");

	/** With the characters that cut a URL apart. */
	private static final String PASSWORD = "s3cret&=x";
	private static String engine;
	private static final List<String> containers = new ArrayList<>();
	private static String rabbitContainer;
	private static String rabbitPort;
	private static String openwirePort;
	private static String amqpPort;
	private static String openwireTlsPort;
	private static String amqpTlsPort;

	@TestHTTPResource("/")
	URL root;

	private Api api;

	@BeforeAll
	static void brokers() throws Exception {
		engine = TestInstallation.engine();
		// TLS on 5671 with a certificate made at start, no client certificate (the installations trust any server certificate)
		String rabbit = TestInstallation.run(engine, "run", "-d", "--rm", "-e", "RABBITMQ_DEFAULT_USER=colibri", "-e", "RABBITMQ_DEFAULT_PASS=" + PASSWORD,
				"-p", "127.0.0.1::5671", "--entrypoint", "sh", RABBIT_IMAGE, "-c",
				"openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost -keyout /tmp/key.pem -out /tmp/cert.pem 2>/dev/null"
						+ " && chmod 644 /tmp/key.pem && printf 'listeners.ssl.default = 5671\\nssl_options.certfile = /tmp/cert.pem\\nssl_options.keyfile = /tmp/key.pem\\n"
						+ "ssl_options.verify = verify_none\\nssl_options.fail_if_no_peer_cert = false\\n' > /etc/rabbitmq/conf.d/90-tls.conf"
						+ " && exec docker-entrypoint.sh rabbitmq-server");
		containers.add(rabbit);
		rabbitContainer = rabbit;
		// TLS too: OpenWire on 61617, AMQP on 5671, with the image's own (self-signed) key
		String activemq = TestInstallation.run(engine, "run", "-d", "--rm", "-p", "127.0.0.1::61616", "-p", "127.0.0.1::5672", "-p", "127.0.0.1::61617",
				"-p", "127.0.0.1::5671", "--entrypoint", "sh", ACTIVEMQ_IMAGE, "-c",
				"sed -i 's#<transportConnectors>#<sslContext><sslContext keyStore=\"file:/opt/apache-activemq/conf/broker.ks\" keyStorePassword=\"password\"/></sslContext>"
						+ "<transportConnectors><transportConnector name=\"ssl\" uri=\"ssl://0.0.0.0:61617\"/><transportConnector name=\"amqps\" uri=\"amqp+ssl://0.0.0.0:5671\"/>#'"
						+ " /opt/apache-activemq/conf/activemq.xml && exec /usr/local/bin/entrypoint.sh activemq console");
		containers.add(activemq);
		rabbitPort = port(rabbit, "5671");
		openwirePort = port(activemq, "61616");
		amqpPort = port(activemq, "5672");
		openwireTlsPort = port(activemq, "61617");
		amqpTlsPort = port(activemq, "5671");
		long deadline = System.currentTimeMillis() + 120_000;
		while (!started(rabbit, "Server startup complete") || !started(activemq, "Connector amqp started")) {
			if (System.currentTimeMillis() > deadline) {
				throw new IllegalStateException("The brokers did not start");
			}
			Thread.sleep(500);
		}
	}

	private static String port(String container, String inside) throws IOException, InterruptedException {
		return TestInstallation.run(engine, "port", container, inside).lines().findFirst().orElseThrow().replaceFirst(".*:", "");
	}

	/** Started as its log says (a forwarded port accepts connections before the broker listens). */
	private static boolean started(String container, String line) throws InterruptedException {
		try {
			return TestInstallation.run(engine, "logs", container).contains(line);
		} catch (IOException e) {
			return false;
		}
	}

	@AfterAll
	static void stopBrokers() throws Exception {
		for (String c : containers) {
			TestInstallation.run(engine, "rm", "-f", "-v", c);
		}
	}

	@BeforeEach
	void api() {
		api = new Api(root);
	}

	/** Writes the rows into the queue with a load, reads them back with an extract. */
	private List<String> roundTrip(String project, String connection) throws Exception {
		api.project(project);
		api.component(project, Api.table("Rows", ROWS).replace("&", "&amp;"));
		api.component(project, connection);
		api.component(project, "<load name=\"Send\" type=\"Stream\"><connection nameref=\"mq\" /><source nameref=\"Rows\" /></load>");
		api.component(project, "<extract name=\"Receive\" type=\"Stream\"><connection nameref=\"mq\" /><columns>3</columns><alias_map>"
				+ "<alias name=\"id\">1</alias><alias name=\"name\">2</alias><alias name=\"amount\">3</alias></alias_map></extract>");
		api.run(project, "loads", "Send");
		return api.rows(project, "extracts", "Receive");
	}

	private static String connection(String protocol, String port, String format, String more) {
		return "<connection name=\"mq\" type=\"MQ\"><host>localhost</host><port>" + port + "</port><protocol>" + protocol + "</protocol>"
				+ "<database>colibri.test." + protocol + "." + format + "</database><messageFormat>" + format + "</messageFormat>"
				+ "<terminationCode>#Quit</terminationCode><delimiter>;</delimiter><quote>\"</quote>" + more + "</connection>";
	}

	/** The broker may still be busy starting when its port is already open. */
	private static Connection connect(ConnectionFactory factory) throws Exception {
		long deadline = System.currentTimeMillis() + 30_000;
		while (true) {
			try {
				return factory.newConnection();
			} catch (IOException e) {
				if (System.currentTimeMillis() > deadline) {
					throw e;
				}
				Thread.sleep(500);
			}
		}
	}

	@Test
	void rabbitMqOverTls() throws Exception {
		String login = "<user>colibri</user><password>" + PASSWORD.replace("&", "&amp;") + "</password><ssl>true</ssl>";
		// as the installations use it: exchange and queue exist, named alike, bound with an empty routing key
		ConnectionFactory factory = new ConnectionFactory();
		factory.setHost("localhost");
		factory.setPort(Integer.parseInt(rabbitPort));
		factory.setUsername("colibri");
		factory.setPassword(PASSWORD);
		factory.useSslProtocol(SSLUtil.context(SSLModes.trust)); // the certificate made at start
		try (Connection c = connect(factory); Channel channel = c.createChannel()) {
			channel.exchangeDeclare("colibri.test.rabbitmq.json", "direct", true);
			channel.queueDeclare("colibri.test.rabbitmq.json", true, false, false, null);
			channel.queueBind("colibri.test.rabbitmq.json", "colibri.test.rabbitmq.json", "");
		}
		assertEquals(EXPECTED, roundTrip("Rabbit", connection("rabbitmq", rabbitPort, "json", login)));
		// what a receiver gets is what Camel 3 sent: the exchange named like the queue, no routing key, no message properties
		api.run("Rabbit", "loads", "Send");
		try (Connection c = factory.newConnection(); Channel channel = c.createChannel()) {
			GetResponse first = channel.basicGet("colibri.test.rabbitmq.json", true);
			assertEquals("colibri.test.rabbitmq.json||{\"amount\":\"10.5\",\"name\":\"Müller; & Söhne\",\"id\":\"1\"}", first.getEnvelope().getExchange() + "|"
					+ first.getEnvelope().getRoutingKey() + "|" + new String(first.getBody(), StandardCharsets.UTF_8));
			assertEquals(new AMQP.BasicProperties.Builder().headers(Map.of()).build().toString(), first.getProps().toString());
			channel.queuePurge("colibri.test.rabbitmq.json");
		}
		// verify: the certificate made at start is in no trust store
		String verify = "Rabbit verify";
		api.project(verify);
		api.component(verify, Api.table("Rows", ROWS).replace("&", "&amp;"));
		api.component(verify, connection("rabbitmq", rabbitPort, "json", login.replace("<ssl>true</ssl>", "<ssl>verify</ssl>")));
		api.component(verify, "<load name=\"Send\" type=\"Stream\"><connection nameref=\"mq\" /><source nameref=\"Rows\" /></load>");
		String log = api.fail(verify, "loads", "Send");
		assertTrue(log.contains("certification path") || log.contains("PKIX") || log.contains("SSL"), log);
		// declared by colibri: before 2026-12 (Camel 3) the writer declared only the exchange, and the rows were lost
		assertEquals(EXPECTED, roundTrip("Rabbit text", connection("rabbitmq", rabbitPort, "string", login + "<declare>true</declare>")));
	}

	@Test
	void activeMq() throws Exception {
		for (String format : List.of("string", "json", "map")) {
			assertEquals(EXPECTED, roundTrip("ActiveMQ " + format, connection("tcp", openwirePort, format, "")), format);
		}
		assertEquals(EXPECTED, roundTrip("AMQP", connection("amqp", amqpPort, "json", "")));
	}

	@Test
	void activeMqOverTls() throws Exception {
		assertEquals(EXPECTED, roundTrip("OpenWire TLS", connection("tcp", openwireTlsPort, "string", "<ssl>trust</ssl>")));
		assertEquals(EXPECTED, roundTrip("AMQP TLS", connection("amqp", amqpTlsPort, "json", "<ssl>trust</ssl>")));
		// verify: the broker's certificate is in no trust store, so no connection
		for (String[] c : new String[][] { { "tcp", openwireTlsPort }, { "amqp", amqpTlsPort } }) {
			String project = "Verify " + c[0];
			api.project(project);
			api.component(project, Api.table("Rows", ROWS).replace("&", "&amp;"));
			api.component(project, connection(c[0], c[1], "json", "<ssl>verify</ssl>"));
			api.component(project, "<load name=\"Send\" type=\"Stream\"><connection nameref=\"mq\" /><source nameref=\"Rows\" /></load>");
			String log = api.fail(project, "loads", "Send");
			// the refused handshake: by the trust check's words, or (seen on GitHub's runners) as the TLS engine closing
			assertTrue(log.contains("certification path") || log.contains("PKIX") || log.contains("SSL") || log.contains("outbound has closed"), log);
		}
	}

	private static final String RABBIT_LOGIN = "<user>colibri</user><password>" + PASSWORD.replace("&", "&amp;") + "</password><ssl>true</ssl>";

	private static ConnectionFactory rabbitFactory() throws Exception {
		ConnectionFactory factory = new ConnectionFactory();
		factory.setHost("localhost");
		factory.setPort(Integer.parseInt(rabbitPort));
		factory.setUsername("colibri");
		factory.setPassword(PASSWORD);
		factory.useSslProtocol(SSLUtil.context(SSLModes.trust));
		return factory;
	}

	/** Exchange and queue named alike, bound with an empty routing key, as the installations have them. */
	private static void declare(String queue) throws Exception {
		try (Connection c = connect(rabbitFactory()); Channel channel = c.createChannel()) {
			channel.exchangeDeclare(queue, "direct", true);
			channel.queueDeclare(queue, true, false, false, null);
			channel.queueBind(queue, queue, "");
		}
	}

	private static void publish(String queue, String... bodies) throws Exception {
		try (Connection c = connect(rabbitFactory()); Channel channel = c.createChannel()) {
			for (String body : bodies) {
				channel.basicPublish(queue, "", null, body.getBytes(StandardCharsets.UTF_8));
			}
		}
	}

	/** An MQ connection on the RabbitMQ broker; {@code queue} and {@code port} may be variables. */
	private static String rabbitConnection(String queue, String port) {
		return "<connection name=\"mq\" type=\"MQ\"><host>localhost</host><port>" + port + "</port><protocol>rabbitmq</protocol><database>" + queue
				+ "</database><messageFormat>json</messageFormat><terminationCode>#Quit</terminationCode><delimiter>;</delimiter><quote>\"</quote>"
				+ RABBIT_LOGIN + "</connection>";
	}

	private static final String RECEIVE = "<extract name=\"Receive\" type=\"Stream\"><connection nameref=\"mq\" /><columns>3</columns><alias_map>"
			+ "<alias name=\"id\">1</alias><alias name=\"name\">2</alias><alias name=\"amount\">3</alias></alias_map></extract>";

	/** A data read of a component, in the background: its answer, rows and execution. */
	private CompletableFuture<JsonNode> read(String project, String scope, String name) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				return api.post("/api/etl/projects/" + Api.encode(project) + "/" + scope + "/" + Api.encode(name) + "/data", Map.of("format", "json", "lines", 1000));
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
	}

	private static List<String> rows(JsonNode answer) {
		List<String> rows = new ArrayList<>();
		for (JsonNode row : answer.path("rows")) {
			List<String> values = new ArrayList<>();
			row.forEach(v -> values.add(v.asText()));
			rows.add(String.join("|", values));
		}
		return rows;
	}

	/**
	 * The broker closes every connection, as Amazon MQ does for its maintenance (stage 2026-12-23, CONNECTION_FORCED): a stream that
	 * worked connects again and goes on, without an error. Before, it ended there as if all rows had come.
	 */
	@Test
	void aRabbitMqStreamConnectsAgainAfterTheBrokerClosedIt() throws Exception {
		String queue = "colibri.test.rabbitmq.reconnect";
		declare(queue);
		String project = "Rabbit reconnect";
		api.project(project);
		api.component(project, rabbitConnection(queue, rabbitPort));
		api.component(project, RECEIVE);
		CompletableFuture<JsonNode> answer = read(project, "extracts", "Receive");
		publish(queue, "{\"id\":\"1\",\"name\":\"before\",\"amount\":\"1\"}");
		Thread.sleep(3000); // the stream has received
		TestInstallation.run(engine, "exec", rabbitContainer, "rabbitmqctl", "close_all_connections", "Node was put into maintenance mode");
		Thread.sleep(1000);
		publish(queue, "{\"id\":\"2\",\"name\":\"after\",\"amount\":\"2\"}", "#Quit");
		JsonNode a = answer.get(90, TimeUnit.SECONDS);
		assertEquals(List.of("1|before|1", "2|after|2"), rows(a), a.toString());
		JsonNode execution = a.path("execution");
		assertTrue(execution.path("status").asText().startsWith("Completed"), execution.toString());
		assertEquals(0, execution.path("errors").asInt(), execution.toString());
	}

	/** A stream that fails ends its read as failed, at once and not only once the log has been written. */
	@Test
	void aFailedRabbitMqStreamFailsItsRead() throws Exception {
		String project = "Rabbit refused";
		api.project(project);
		api.component(project, rabbitConnection("colibri.test.rabbitmq.refused", String.valueOf(freePort())));
		api.component(project, RECEIVE);
		JsonNode a = read(project, "extracts", "Receive").get(90, TimeUnit.SECONDS);
		JsonNode execution = a.path("execution");
		assertEquals("Failed", execution.path("status").asText(), execution.toString());
		assertTrue(execution.path("firstError").asText().contains("Connection refused"), execution.toString());
	}

	/**
	 * Two streams in a parallel loop, as the Live cube reads its systems: when one fails after it worked, the loop fails and stops the
	 * other one, instead of going on without it (stage 2026-12-23: one system without live data for 25 minutes, unnoticed).
	 */
	@Test
	void aFailedStreamOfAParallelLoopStopsTheOtherOnes() throws Exception {
		String waiting = "colibri.test.rabbitmq.loop.waiting";
		String failing = "colibri.test.rabbitmq.loop.failing";
		declare(waiting);
		declare(failing);
		String project = "Rabbit loop";
		api.project(project);
		api.send("PUT", "/api/etl/projects/" + Api.encode(project) + "/variables/Queue", "application/json",
				"{\"name\":\"Queue\",\"value\":\"\"}".getBytes(StandardCharsets.UTF_8));
		api.component(project, rabbitConnection("${Queue}", rabbitPort));
		api.component(project, RECEIVE);
		api.component(project, Api.table("Systems", "Queue", waiting, failing));
		api.component(project, "<transform name=\"Streams\" type=\"TableLoop\"><sources><source nameref=\"Receive\" /></sources>"
				+ "<loops><loop nameref=\"Systems\" /></loops><parallel>2</parallel><streaming>true</streaming></transform>");
		CompletableFuture<JsonNode> answer = read(project, "transforms", "Streams");
		publish(waiting, "{\"id\":\"1\",\"name\":\"waiting\",\"amount\":\"1\"}");
		publish(failing, "{\"id\":\"2\",\"name\":\"failing\",\"amount\":\"2\"}");
		Thread.sleep(3000); // both streams run
		TestInstallation.run(engine, "exec", rabbitContainer, "rabbitmqctl", "delete_queue", failing); // its next receive fails
		JsonNode a = answer.get(90, TimeUnit.SECONDS);
		JsonNode execution = a.path("execution");
		assertEquals("Failed", execution.path("status").asText(), execution.toString());
		assertTrue(execution.path("finished").asBoolean(), execution.toString());
		// the waiting stream was stopped: nobody consumes its queue any more
		String noConsumer = java.util.regex.Pattern.quote(waiting) + "\\s+0";
		long deadline = System.currentTimeMillis() + 30_000;
		String consumers = TestInstallation.run(engine, "exec", rabbitContainer, "rabbitmqctl", "list_queues", "-q", "name", "consumers");
		while (consumers.lines().noneMatch(l -> l.strip().matches(noConsumer)) && System.currentTimeMillis() < deadline) {
			Thread.sleep(500);
			consumers = TestInstallation.run(engine, "exec", rabbitContainer, "rabbitmqctl", "list_queues", "-q", "name", "consumers");
		}
		String found = consumers;
		assertTrue(found.lines().anyMatch(l -> l.strip().matches(noConsumer)), found);
	}

	/** A local port nothing listens on. */
	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}
}
