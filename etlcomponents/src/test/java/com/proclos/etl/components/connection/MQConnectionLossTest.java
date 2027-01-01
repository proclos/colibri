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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ConnectException;

import org.apache.camel.RuntimeCamelException;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpAuthenticationException;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.AmqpIOException;
import org.springframework.amqp.rabbit.core.ConsumeOkNotReceivedException;

import com.rabbitmq.client.AuthenticationFailureException;
import com.rabbitmq.client.ShutdownSignalException;

/** Which errors of a working MQ stream are a broker that went away, to connect again, and which fail the stream at once. */
class MQConnectionLossTest {

	/** As on stage 2026-12-23: the broker closed the connection for its maintenance, Camel and Spring wrap it. */
	@Test
	void aConnectionTheBrokerClosedIsLost() {
		ShutdownSignalException forced = new ShutdownSignalException(true, false, null, null);
		assertTrue(MQConnection.isConnectionLoss(new RuntimeCamelException(new AmqpConnectException(forced))));
		assertTrue(MQConnection.isConnectionLoss(new RuntimeCamelException(new AmqpConnectException(new ConnectException("Connection refused")))));
	}

	/** As on stage 2026-12-27: the broker did not confirm the consumer within the receive's second, the connection itself stayed open. */
	@Test
	void aConsumerNotConfirmedInTimeIsRetried() {
		assertTrue(MQConnection.isConnectionLoss(new RuntimeCamelException(
				new ConsumeOkNotReceivedException("Blocking receive, consumer failed to consume within 1000 ms"))));
	}

	/** A channel error (no such queue, access refused) is the request's fault: it stays an error. */
	@Test
	void aChannelErrorIsNotALoss() {
		ShutdownSignalException channel = new ShutdownSignalException(false, false, null, null);
		assertFalse(MQConnection.isConnectionLoss(new RuntimeCamelException(new AmqpIOException(new java.io.IOException(channel)))));
	}

	@Test
	void aFailedLoginIsNotALoss() {
		assertFalse(MQConnection.isConnectionLoss(new AmqpAuthenticationException(new AuthenticationFailureException("ACCESS_REFUSED"))));
		assertFalse(MQConnection.isConnectionLoss(new AmqpConnectException(new AuthenticationFailureException("ACCESS_REFUSED"))));
	}

	@Test
	void otherErrorsAreNotALoss() {
		assertFalse(MQConnection.isConnectionLoss(new IllegalArgumentException("bad message")));
		assertFalse(MQConnection.isConnectionLoss(null));
	}
}
