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

import com.proclos.etl.core.util.Errors;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Exchange;
import org.apache.camel.PollingConsumer;
import org.apache.camel.ProducerTemplate;
import javax.net.ssl.TrustManager;

import org.apache.activemq.ActiveMQSslConnectionFactory;
import org.apache.camel.component.activemq.ActiveMQComponent;
import org.apache.camel.component.amqp.AMQPComponent;
import org.apache.camel.component.jms.JmsComponent;
import org.apache.camel.component.springrabbit.SpringRabbitMQComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.messaginghub.pooled.jms.JmsPoolConnectionFactory;
import org.springframework.amqp.AmqpAuthenticationException;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.ConsumeOkNotReceivedException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.json.JSONObject;

import com.rabbitmq.client.PossibleAuthenticationFailureException;
import com.rabbitmq.client.ShutdownSignalException;

import com.proclos.etl.components.common.JsonQuery;
import com.proclos.etl.components.common.JsonQuery.QueryTree;
import com.proclos.etl.components.connection.processor.JsonProcessor;
import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IStreamReadable;
import com.proclos.etl.core.connection.IStreamWritable;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.joc.JocTls;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.writer.IWriter;

import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvReader.CsvReaderBuilder;
import de.siegmar.fastcsv.reader.CsvRecordHandler;
import de.siegmar.fastcsv.writer.CsvWriter;
import de.siegmar.fastcsv.writer.CsvWriter.CsvWriterBuilder;

public class MQConnection extends Connection implements IStreamWritable, IStreamReadable {

	public enum MessageFormats {
		STRING, MAP, JSON
	}

	public enum MQProtocols {
		TCP, AMQP, RABBITMQ
	}

	private class MQWriter implements IWriter {

		private int lines = 0;
		private CsvWriterBuilder builder;

		@Override
		public void write(IProcessor rows) throws ComponentRuntimeException {
			if (MessageFormats.STRING.equals(messageFormat)) {
				builder = CsvWriter.builder().fieldSeparator(getDelimiter().toCharArray()[0]).autoFlush(true);
				if (!StringUtils.isAllEmpty(getQuote())) {
					builder.quoteCharacter(getQuote().toCharArray()[0]);
				} else {
					builder.quoteCharacter(Character.MIN_VALUE);
				}
			}
			ProducerTemplate template = openProducerTemplate();
			Row row = rows.next();
			while (row != null) {
				lines++;
				switch (messageFormat) {
				case MAP: {
					Map<String, Object> map = new HashMap<String, Object>();
					for (IColumn c : row.getColumns()) {
						map.put(c.getName(), c.getValue());
					}
					sendBody(template, map);
					break;
				}
				case JSON: {
					JSONObject json = new JSONObject();
					for (IColumn c : row.getColumns()) {
						String value = c.getValueAsString();
						if (!StringUtils.isAllBlank(value)) {
							json.put(c.getName(), value);
						}
					}
					log.debug("Sending message: " + json.toString());
					sendBody(template, json.toString());
					break;
				}
				default: {
					StringWriter writer = new StringWriter();
					builder.build(writer).writeRecord(row.getColumnValues());
					sendBody(template, writer.toString().trim());
				}
				}
				row = rows.next();
			}
			if (getTerminationCode() != null) {
				switch (messageFormat) {
				case MAP: {
					Map<String, Object> map = new HashMap<String, Object>();
					map.put(getTerminationCode(), getTerminationCode());
					sendBody(template, map);
					break;
				}
				default:
					sendBody(template, getTerminationCode());
				}
			}
			try {
				stopProducerTemplate(template);
			} catch (Exception e) {
				throw new ComponentRuntimeException("Cannot stop MQ producer.", e);
			}
		}

		@Override
		public int getLinesOut() {
			return lines;
		}

	}

	private class MQProcessor extends Processor {

		private Row row;
		private PollingConsumer consumer;
		ConsumerTemplate template;
		private int size;
		private int consumed = 0;
		private CsvReaderBuilder builder;
		private IProcessor subprocessor;

		/** A receive has worked: from then on, a lost connection is the broker going away (maintenance, failover) and is retried. */
		private boolean received = false;
		/** When the connection was lost, null while it works. */
		private Instant lostSince;
		private int attempts;

		/**
		 * Waits and opens the consumer again after the connection to the broker was lost; gives up after {@link #RECONNECT_LIMIT}, so
		 * that the stream fails and its job is restarted.
		 */
		private void reconnect(Exception loss) throws Exception {
			Instant now = Instant.now();
			if (lostSince == null) {
				lostSince = now;
				attempts = 0;
				log.warn("Lost the connection to " + getDatabase() + ", connecting again: " + Errors.describe(loss));
			} else if (Duration.between(lostSince, now).compareTo(RECONNECT_LIMIT) > 0) {
				throw new ComponentRuntimeException("No connection to " + getDatabase() + " for " + RECONNECT_LIMIT.toMinutes() + " minutes: "
						+ Errors.describe(loss), loss);
			}
			long delay = Math.min(RECONNECT_MAX_DELAY_MILLIS, 1000L << Math.min(attempts++, 5)); // 1, 2, 4 ... 30 s
			for (long waited = 0; waited < delay && !isClosed() && isExecutable() && !getState().isDisconnectStreams(); waited += 250) {
				Thread.sleep(250);
			}
			if (isClosed() || !isExecutable() || getState().isDisconnectStreams()) {
				return; // stopped meanwhile: the stream ends, nothing to open again
			}
			synchronized (MQConnection.this) { // a new consumer: the old one may hold the broken channel
				if (consumer != null) {
					try {
						consumer.stop();
					} catch (Exception e) {
						log.debug("Error stopping the consumer of the lost connection: " + Errors.describe(e));
					}
				}
				consumer = open().getEndpoint(getEndpointURI()).createPollingConsumer();
				consumer.start();
			}
		}

		public MQProcessor(CamelContext context, Row row, int size) {
			this.row = row;
			this.size = size;

		}

		private boolean checkSubprocessor(Row row) throws ComponentRuntimeException {
			if (subprocessor != null && !subprocessor.isClosed()) {
				Row subrow = subprocessor.next();
				if (subrow != null) {
					for (IColumn c : subrow.getColumns()) {
						IColumn target = row.getColumn(c.getName());
						if (target != null) {
							target.setValue(c.getValue());
						}
					}
					return true;
				}
			}
			return false;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			if (size > 0 && consumed >= size)
				return false;
			if (checkSubprocessor(row)) { // check if we can deliver rows from subprocessor
				return true;
			}
			Object body = null;
			while (!isClosed() && isExecutable() && !getState().isDisconnectStreams() && body == null) {
				// synchronized against MQConnection's own monitor (see openProducerTemplate()'s comment) so a
				// concurrent close() on this shared connection can't tear down the context mid-poll; scoped to a
				// single poll call (not the whole while loop) so close() can still interject between polls.
				Exchange exchange;
				try {
					synchronized (MQConnection.this) {
						exchange = consumer.receive(1000);
					}
					if (exchange != null && exchange.isFailed()) {
						throw exchange.getException();
					}
				} catch (Exception e) {
					if (!received || !isConnectionLoss(e)) {
						throw e; // not a broker that went away from a working stream: login, queue, configuration
					}
					reconnect(e);
					continue;
				}
				received = true;
				if (lostSince != null) {
					log.info("Receiving from " + getDatabase() + " again after " + Duration.between(lostSince, Instant.now()).toSeconds()
							+ " s without the broker.");
					lostSince = null;
				}
				if (exchange != null) {
					body = exchange.getMessage().getBody();
				}
			}
			if (body == null) {
				cleanUp();
				return false;
			}
			if (body instanceof byte[] bytes) { // RabbitMQ: text only when the sender said so (content type)
				body = new String(bytes, StandardCharsets.UTF_8);
			}
			if (logMessages) {
				logMessage(body.toString());
			}
			switch (getMessageFormat()) {
			case JSON: {
				if (body.toString().equals(getTerminationCode()))
					return false;
				if (queryTree == null) { // flat json structure, columns given by alias map
					JSONObject json = new JSONObject(body.toString());
					for (IColumn c : row.getColumns()) {
						if (json.has(c.getName())) {
							Object o = json.get(c.getName());
							c.setValue(o);
						} else {
							c.setValue(null);
						}
					}
				} else {
					// do not register this processor in context, since we have many shortlived of them
					subprocessor = new JsonProcessor(IOUtils.toInputStream(body.toString(), Charset.defaultCharset()), queryTree, new AliasMap(), getEncoding(),
							size);
					subprocessor.setFacet(Facets.HIDDEN);
					subprocessor.setOwner(getOwner());
					subprocessor.initialize();
					if (checkSubprocessor(row)) {
						// DEBUG CODE- REMOVE. ATTENTION: checkSubpressor needs still be called!!!
						boolean allEmpty = true;
						for (IColumn c : subprocessor.current().getColumns()) {
							if (c.getValue() != null) {
								allEmpty = false;
								break;
							}
						}
						if (allEmpty) {
							log.warn("ALL FIELDS EMPTY: " + body.toString());
						}
					}
				}
				break;
			}
			case MAP: {
				if (body instanceof Map) {
					@SuppressWarnings("unchecked")
					Map<String, Object> map = (Map<String, Object>) body;
					if (map.containsKey(getTerminationCode()))
						return false;
					for (IColumn c : row.getColumns()) {
						c.setValue(map.get(c.getName()));
					}
					break;
				}
			}
			case STRING: {
				CsvRecordHandler handler = CsvRecordHandler.builder().maxFields(16_384).maxFieldSize(16_777_216).build();
				List<String> line = builder.build(handler, body.toString()).iterator().next().getFields();
				if (line.get(0).equals(getTerminationCode()))
					return false;
				for (int i = 0; i < Math.min(row.size(), line.size()); i++) {
					row.getColumn(i).setValue(line.get(i));
				}
			}
			}
			consumed++;
			return true;
		}

		@Override
		protected Row getRow() {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			try {
				synchronized (MQConnection.this) {
					open(); // ensure context is initialized and started before use; reentrant, so safe even though open() is also synchronized
					template = context.createConsumerTemplate();
					consumer = template.getCamelContext().getEndpoint(getEndpointURI()).createPollingConsumer();
					consumer.start();
				}
				builder = CsvReader.builder().fieldSeparator(getDelimiter().toCharArray()[0]).allowExtraFields(true).allowMissingFields(true);
				if (!StringUtils.isAllEmpty(getQuote())) {
					builder.quoteCharacter(getQuote().toCharArray()[0]);
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}

		}

		@Override
		protected synchronized void cleanUp() {
			// nested lock on the outer MQConnection's monitor too - this method's own "synchronized" only
			// guards against concurrent cleanUp() on this one MQProcessor, not against a concurrent close()
			// on the shared connection tearing down consumer/template out from under us.
			synchronized (MQConnection.this) {
				if (consumer != null) {
					try {
						consumer.stop();
					} catch (Exception e) {
						log.warn("Error stopping consumer", e);
					} finally {
						consumer = null;
					}
				}
				if (template != null) {
					try {
						template.stop();
					} catch (Exception e) {
						log.warn("Error stopping template", e);
					} finally {
						template = null;
					}
				}
			}
		}

	}

	/**
	 * Messages as Camel 3 sent them (receivers may tell the body's kind by its properties): the text in UTF-8 and no properties
	 * (spring-rabbitmq would add content type, encoding, priority and persistent delivery). A received body stays bytes.
	 */
	private static final class AsCamel3 implements MessageConverter {

		@Override
		public Message toMessage(Object body, MessageProperties properties) {
			properties.setContentType(null);
			properties.setContentEncoding(null);
			properties.setDeliveryMode(null);
			properties.setPriority(null);
			return new Message(body instanceof byte[] bytes ? bytes : String.valueOf(body).getBytes(StandardCharsets.UTF_8), properties);
		}

		@Override
		public Object fromMessage(Message message) {
			return message.getBody();
		}
	}

	private CamelContext context;
	private CachingConnectionFactory rabbitFactory;
	private JmsPoolConnectionFactory jmsPool;
	private String quote;
	private String delimiter;
	private String terminationCode;
	private IWriter writer = new MQWriter();
	private MessageFormats messageFormat;
	private String protocol;
	private boolean forceRabbitMQ = false;
	private boolean declare = false;
	private SSLModes sslMode = SSLModes.off;
	private boolean logMessages = false;
	private QueryTree queryTree;
	private boolean exclusive = false;

	private static final Logger log = LogManager.getLogger(MQConnection.class);

	/** How long a stream that has worked waits for its broker to come back before it fails. */
	static final Duration RECONNECT_LIMIT = Duration.ofMinutes(10);
	private static final long RECONNECT_MAX_DELAY_MILLIS = 30_000;

	/**
	 * Whether the error says that the broker's connection is gone (closed by the broker, network) or that the broker did not answer in
	 * time, not that the request was wrong: a failed login or a channel error (no such queue, access refused) is not retried.
	 */
	static boolean isConnectionLoss(Throwable error) {
		boolean transport = false;
		for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
			if (t instanceof AmqpAuthenticationException || t instanceof PossibleAuthenticationFailureException) {
				return false;
			}
			if (t instanceof ShutdownSignalException signal) {
				return signal.isHardError(); // the connection closed (CONNECTION_FORCED), not one channel
			}
			if (t instanceof AmqpConnectException || t instanceof IOException
					|| t instanceof ConsumeOkNotReceivedException) { // a stall here, in the network or at the broker
				transport = true;
			}
		}
		return transport;
	}

	public MQConnection() {
		super();
		getConfigurator().setXmlConverter(JsonQuery::convert);
	}

	protected String getConnectionUrl() {
		StringBuffer parameters = new StringBuffer();
		for (Object key : getConnectionParameters().keySet()) {
			parameters.append("&" + key.toString() + "=" + getConnectionParameters().getProperty(key.toString()));
		}
		if (parameters.length() > 0)
			parameters.replace(0, 1, "?");
		String protocol = getProtocol().toLowerCase();
		if (isSsl()) {
			protocol = "amqp".equals(protocol) ? "amqps" : "ssl"; // OpenWire over TLS is "ssl"
			if (sslMode == SSLModes.trust) { // any certificate, any name
				parameters.append(parameters.length() == 0 ? "?" : "&").append("amqps".equals(protocol) ? "transport.trustAll=true&transport.verifyHost=false" : "socket.verifyHostName=false");
			}
		}
		return protocol + "://" + getHost() + (getPort() != null ? ":" + getPort() : "") + parameters.toString();
	}

	protected String getComponentName() {
		try {
			MQProtocols p = MQProtocols.valueOf(getProtocol().toUpperCase());
			switch (p) {
			case AMQP:
				return getProtocol();
			case RABBITMQ:
				return "spring-rabbitmq";
			case TCP:
				return "activemq";
			default:
				return getProtocol();
			}
		} catch (Exception e) {
			return "activemq";
		}
	}

	private boolean isSsl() {
		return sslMode != SSLModes.off;
	}

	/** OpenWire over TLS: the JVM's trust store and the host name checked, or for {@code trust} any certificate; pooled as without TLS. */
	private JmsComponent activeMQOverTls() {
		ActiveMQSslConnectionFactory tls = new ActiveMQSslConnectionFactory(getConnectionUrl());
		if (sslMode == SSLModes.trust) {
			tls.setKeyAndTrustManagers(null, new TrustManager[] { JocTls.trustAllManager() }, null);
		}
		jmsPool = new JmsPoolConnectionFactory();
		jmsPool.setConnectionFactory(tls);
		ActiveMQComponent component = new ActiveMQComponent();
		component.setConnectionFactory(jmsPool);
		return component;
	}

	/**
	 * The {@code ssl} option: {@code verify}, {@code trust}, {@code off} as for files; {@code true} is {@code trust} (what it
	 * always did), {@code false} or none is {@code off}.
	 */
	static SSLModes sslMode(String value) {
		String v = value == null ? "" : value.trim().toLowerCase();
		return switch (v) {
		case "", "false" -> SSLModes.off;
		case "true" -> SSLModes.trust;
		default -> SSLModes.valueOf(v);
		};
	}

	@Override
	public synchronized CamelContext open() throws ComponentRuntimeException {
		try {
			if (context == null) {
				context = new DefaultCamelContext();
				if (!forceRabbitMQ) {
					JmsComponent component = null;
					try {
						MQProtocols p = MQProtocols.valueOf(getProtocol().toUpperCase());
						switch (p) {
						case AMQP:
							AMQPComponent amqp = new AMQPComponent();
							amqp.setBrokerUrl(getConnectionUrl()); // else Camel builds its own address from host and port (default localhost:5672)
							component = amqp;
							break;
						default:
							component = isSsl() ? activeMQOverTls() : ActiveMQComponent.activeMQComponent(getConnectionUrl());
							break;
						}
					} catch (Exception e) {
						component = ActiveMQComponent.activeMQComponent(getConnectionUrl());
					}

					if (StringUtils.isNotBlank(getUser())) {
						component.setUsername(getUser());
						component.setPassword(getPassword());
					}
					context.addComponent(getComponentName(), component);
				} else {
					rabbitFactory = new CachingConnectionFactory(getHost(), StringUtils.isNotBlank(getPort()) ? Integer.parseInt(getPort().trim()) : (isSsl() ? 5671 : 5672));
					if (getUser() != null) {
						rabbitFactory.setUsername(getUser());
						rabbitFactory.setPassword(getPassword());
					}
					if (isSsl()) {
						rabbitFactory.getRabbitConnectionFactory().useSslProtocol(SSLUtil.context(sslMode));
						if (sslMode == SSLModes.verify) {
							rabbitFactory.getRabbitConnectionFactory().enableHostnameVerification();
						}
					}
					SpringRabbitMQComponent component = new SpringRabbitMQComponent();
					component.setConnectionFactory(rabbitFactory);
					component.setMessageConverter(new AsCamel3());
					context.addComponent(getComponentName(), component);
				}
				context.start();
			}
			return context;
		} catch (Exception e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	@Override
	public synchronized void close() {
		if (context != null) {
			try {
				context.shutdown();
			} catch (Exception e) {
				log.warn("Cannot close MQ connection: " + Errors.describe(e), Errors.internal(e));
			} finally {
				context = null;
				if (rabbitFactory != null) {
					rabbitFactory.destroy();
					rabbitFactory = null;
				}
				if (jmsPool != null) {
					jmsPool.stop();
					jmsPool = null;
				}
			}
		}
	}

	// The methods below are synchronized on this same monitor as open()/close() (Java's synchronized
	// is reentrant, so open() may safely call open() again from within one of these). This closes the
	// gap left by only synchronizing open()/close() themselves: a caller could previously grab a valid
	// CamelContext from open(), then have a concurrent close() (e.g. from a sibling parallel branch
	// sharing this connection under cacheReuse) shut that same context down mid-use, leaving the caller
	// to operate on a torn-down context (symptom: CamelContext.getTypeConverter() returns null). Each
	// Camel call is wrapped individually - not the whole write()/read loop - so a close() can still
	// interject between rows/polls instead of waiting out an entire long-running transfer.
	private synchronized ProducerTemplate openProducerTemplate() throws ComponentRuntimeException {
		CamelContext camelContext = open();
		ProducerTemplate template = camelContext.createProducerTemplate();
		template.start();
		return template;
	}

	private synchronized void sendBody(ProducerTemplate template, Object body) throws ComponentRuntimeException {
		try {
			template.sendBody(getEndpointURI(), body);
		} catch (CamelExecutionException e) { // says only "on the exchange": the reason is the innermost cause (TLS, login, ...)
			Throwable root = e;
			while (root.getCause() != null && root.getCause() != root) {
				root = root.getCause();
			}
			throw new ComponentRuntimeException("Cannot send to " + getDatabase() + ": " + Errors.describe(root), e);
		}
	}

	private synchronized void stopProducerTemplate(ProducerTemplate template) throws Exception {
		template.stop();
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	protected String getHost() {
		return (super.getHost() != null) ? super.getHost() : "localhost";
	}

	protected String getProtocol() {
		return protocol;
	}

	public String getDelimiter() {
		return delimiter;
	}

	public String getQuote() {
		return quote;
	}

	public String getTerminationCode() {
		return terminationCode;
	}

	public String getEndpointURI() {

		if (!forceRabbitMQ) {
			return getComponentName() + ":queue:" + getDatabase();
		} else {
			// as Camel 3's rabbitmq endpoint did: sent to the exchange named like the queue, with an empty routing key; read from the
			// queue. Exchange and queue are declared only if asked (spring-rabbitmq declares by default), durable, not deleted when unused. Values URL-encoded: an '&'
			// or '=' in a name shifts the parameters.
			StringBuilder builder = new StringBuilder();
			builder.append("spring-rabbitmq:" + urlEncode(getDatabase()));
			builder.append("?queues=" + urlEncode(getDatabase()));
			builder.append("&autoDeclare=" + declare);
			builder.append("&autoDeclareProducer=" + declare);
			builder.append("&arg.queue.durable=true"); // as Camel 3 declared them; RabbitMQ 4 refuses queues that are neither durable nor exclusive
			builder.append("&arg.queue.exclusive=" + exclusive); // Camel 3's "exclusive": the queue, if declared
			return builder.toString();
		}

	}

	private static String urlEncode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	public String getDatabase() {
		return (super.getDatabase() != null) ? super.getDatabase() : getName();
	}

	public MessageFormats getMessageFormat() {
		return messageFormat;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			delimiter = getParameter("delimiter", ",");
			quote = getParameter("quote", "\"");
			terminationCode = getParameter("terminationCode", null);
			messageFormat = MessageFormats.valueOf(getParameter("messageFormat", MessageFormats.STRING.name()).toUpperCase());
			if (quote.equalsIgnoreCase("NONE"))
				quote = "";
			protocol = getParameter("protocol", "tcp");
			forceRabbitMQ = MQProtocols.RABBITMQ.toString().equals(protocol.toUpperCase());
			declare = Boolean.valueOf(getParameter("declare", "false"));
			exclusive = Boolean.valueOf(getParameter("exclusive", "false"));
			sslMode = sslMode(getParameter("ssl", null));
			logMessages = Boolean.valueOf(getParameter("logMessages", "false"));
			Element treeQuery = getConfigurator().getXML().getChild("treeQuery");
			if (treeQuery != null) {
				if (!MessageFormats.JSON.equals(messageFormat)) {
					throw new ConfigurationException("Tree query is only allowed for json format.");
				}
				queryTree = new JsonQuery().parseQuery(treeQuery);
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	protected void logMessage(String message) {
		File tempDir = new File(System.getProperty("java.io.tmpdir"));
		try {
			File tempFile = File.createTempFile(getName() + DateTimeFormatter.ofPattern("yyyy-MM-dd_HH:mm:ss").format(LocalDateTime.now()), ".json", tempDir);
			tempFile.deleteOnExit();
			try (FileWriter fileWriter = new FileWriter(tempFile, true); BufferedWriter bw = new BufferedWriter(fileWriter)) {
				bw.write(message);
				bw.flush();
			}
		} catch (Exception e) {
			log.warn("Message cannot be written to temp directory: " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return null;
	}

	@Override
	public IProcessor getProcessor(IAliasMap map, int size, long timeout) throws ComponentRuntimeException {
		Row row = queryTree == null ? map.getOutputDescription() : JsonQuery.getRowFromQuery(queryTree, map);
		return initProcessor(new MQProcessor(open(), row, size), Facets.CONNECTION);
	}

	@Override
	public IWriter getWriter(boolean append, int bufferSizeInKB) throws ComponentRuntimeException {
		return writer;
	}

	@Override
	public boolean isWriteable() {
		return true;
	}

}
