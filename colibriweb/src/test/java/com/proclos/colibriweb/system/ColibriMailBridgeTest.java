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

package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import io.vertx.core.Vertx;

/**
 * Stage, 2026-09-26: after an SMTP connection stalled (connected, never greeted), every later mail timed out until
 * a restart -- the Quarkus mailer's client has no idle timeout, so stalled connections keep their pool slots forever.
 * The bridge's own client closes a stalled connection, so the pool recovers as soon as the server answers again.
 * (Each stalled send itself ends by the bridge's send timeout: Vert.x frees the slot but never completes that send.)
 */
class ColibriMailBridgeTest {

    private Vertx vertx;
    private FakeSmtp server;

    @AfterEach
    void tearDown() throws Exception {
        if (server != null) {
            server.close();
        }
        if (vertx != null) {
            vertx.close().toCompletionStage().toCompletableFuture().get();
        }
    }

    @Test
    void stalledConnectionsDoNotBlockTheMailerForever() throws Exception {
        server = new FakeSmtp();
        vertx = Vertx.vertx();
        ColibriMailBridge bridge = bridge(server.port());

        server.stalled.set(true);
        // more stalls than the pool has slots
        for (int i = 0; i < 3; i++) {
            assertThrows(Exception.class, () -> bridge.sendMail(List.of("b@example.com"), "s", "t", List.of()));
        }

        server.stalled.set(false);
        bridge.sendMail(List.of("b@example.com"), "subject", "body", List.of());
        assertEquals(1, server.delivered.get());
        bridge.close();
    }

    /** The image has no mail server built in: a job that sends mail must say so, not pass or time out. */
    @Test
    void withoutASenderTheMailFailsWithTheReason() {
        vertx = Vertx.vertx();
        ColibriMailBridge bridge = bridge(1);
        bridge.from = Optional.empty();
        Exception e = assertThrows(IllegalStateException.class, () -> bridge.sendMail(List.of("b@example.com"), "s", "t", List.of()));
        assertTrue(e.getMessage().contains("quarkus.mailer.host"), e.getMessage());
    }

    private ColibriMailBridge bridge(int port) {
        ColibriMailBridge b = new ColibriMailBridge();
        b.vertx = vertx;
        b.mock = Optional.of(false);
        b.host = "127.0.0.1";
        b.port = OptionalInt.of(port);
        b.username = Optional.empty();
        b.password = Optional.empty();
        b.from = Optional.of("a@example.com");
        b.tls = Optional.of(false);
        b.startTls = "DISABLED";
        b.login = "DISABLED";
        b.authMethods = Optional.empty();
        b.ownHostName = Optional.empty();
        b.maxPoolSize = 2;
        b.idleTimeout = Duration.ofSeconds(1);
        b.sendTimeout = Duration.ofSeconds(3);
        return b;
    }

    /** Minimal SMTP server; while {@code stalled}, it accepts connections but never greets. */
    private static class FakeSmtp implements AutoCloseable {
        final AtomicBoolean stalled = new AtomicBoolean();
        final AtomicInteger delivered = new AtomicInteger();
        private final ServerSocket socket = new ServerSocket(0);

        FakeSmtp() throws Exception {
            Thread t = new Thread(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket c = socket.accept();
                        Thread h = new Thread(() -> handle(c));
                        h.setDaemon(true);
                        h.start();
                    } catch (Exception e) {
                        return;
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        int port() {
            return socket.getLocalPort();
        }

        private void handle(Socket c) {
            try (c) {
                if (stalled.get()) {
                    // hold the connection open without a word, until the client gives up on it
                    c.getInputStream().readAllBytes();
                    return;
                }
                BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.US_ASCII));
                OutputStream out = c.getOutputStream();
                write(out, "220 fake ESMTP");
                boolean data = false;
                String line;
                while ((line = in.readLine()) != null) {
                    if (data) {
                        if (line.equals(".")) {
                            data = false;
                            delivered.incrementAndGet();
                            write(out, "250 queued");
                        }
                        continue;
                    }
                    String u = line.toUpperCase();
                    if (u.startsWith("DATA")) {
                        data = true;
                        write(out, "354 go ahead");
                    } else if (u.startsWith("QUIT")) {
                        write(out, "221 bye");
                        return;
                    } else {
                        write(out, "250 ok");
                    }
                }
            } catch (Exception e) {
                // connection closed by the client
            }
        }

        private static void write(OutputStream out, String s) throws Exception {
            out.write((s + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        @Override
        public void close() throws Exception {
            socket.close();
        }
    }
}
