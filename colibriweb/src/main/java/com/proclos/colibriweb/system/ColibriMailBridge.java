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

import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.mailer.Mail;
import io.quarkus.mailer.Mailer;
import io.quarkus.runtime.LaunchMode;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.mail.LoginOption;
import io.vertx.ext.mail.MailAttachment;
import io.vertx.ext.mail.MailClient;
import io.vertx.ext.mail.MailConfig;
import io.vertx.ext.mail.MailMessage;
import io.vertx.ext.mail.StartTLSOptions;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * Sends ETL mails (mail components, job error notifications).
 * <p>
 * Real mails go through an own Vert.x mail client built from the same {@code quarkus.mailer.*} settings, instead of the
 * Quarkus {@link Mailer}: Quarkus configures its client without a socket idle timeout, so a connection that stalls
 * (connected, but the SMTP server never answers) stays open forever and keeps its pool slot. The blocking mailer's own
 * timeout only stops waiting, it does not close the connection -- after {@code max-pool-size} such stalls every later
 * send waits for a free slot and times out, even once the server answers again, until a restart. The idle timeout
 * here closes a stalled connection and frees its slot. (Measured with vertx-mail-client 4.5: the send that was using
 * it is never completed, so {@code colibri.mail.send-timeout} is what ends that send, with a TimeoutException.) Mock
 * mode (the default in dev and test) still uses the Quarkus mailer and its mock mailbox.
 */
@ApplicationScoped
@Named("ColibriMailBridge")
public class ColibriMailBridge implements com.proclos.etl.core.util.IMailBridge {

    @Inject
    Mailer mailer;

    @Inject
    Vertx vertx;

    @ConfigProperty(name = "quarkus.mailer.mock")
    Optional<Boolean> mock;

    @ConfigProperty(name = "quarkus.mailer.host", defaultValue = "localhost")
    String host;

    @ConfigProperty(name = "quarkus.mailer.port")
    OptionalInt port;

    @ConfigProperty(name = "quarkus.mailer.username")
    Optional<String> username;

    @ConfigProperty(name = "quarkus.mailer.password")
    Optional<String> password;

    @ConfigProperty(name = "quarkus.mailer.from")
    Optional<String> from;

    @ConfigProperty(name = "quarkus.mailer.tls")
    Optional<Boolean> tls;

    @ConfigProperty(name = "quarkus.mailer.ssl", defaultValue = "false")
    boolean ssl;

    @ConfigProperty(name = "quarkus.mailer.trust-all", defaultValue = "false")
    boolean trustAll;

    @ConfigProperty(name = "quarkus.mailer.start-tls", defaultValue = "OPTIONAL")
    String startTls;

    @ConfigProperty(name = "quarkus.mailer.login", defaultValue = "NONE")
    String login;

    @ConfigProperty(name = "quarkus.mailer.auth-methods")
    Optional<String> authMethods;

    @ConfigProperty(name = "quarkus.mailer.own-host-name")
    Optional<String> ownHostName;

    @ConfigProperty(name = "quarkus.mailer.max-pool-size", defaultValue = "10")
    int maxPoolSize;

    /** No traffic on an SMTP connection for this long closes it and frees its pool slot. */
    @ConfigProperty(name = "colibri.mail.idle-timeout", defaultValue = "60S")
    Duration idleTimeout;

    /** Upper bound for one blocking send -- the only thing that ends a send whose connection stalled. */
    @ConfigProperty(name = "colibri.mail.send-timeout", defaultValue = "90S")
    Duration sendTimeout;

    private MailClient client;

    private boolean isMock() {
        return mock.orElse(LaunchMode.current().isDevOrTest());
    }

    private synchronized MailClient client() {
        if (client == null) {
            MailConfig cfg = new MailConfig()
                    .setHostname(host)
                    .setStarttls(StartTLSOptions.valueOf(startTls.toUpperCase()))
                    .setLogin(LoginOption.valueOf(login.toUpperCase()))
                    .setSsl(ssl || tls.orElse(trustAll))
                    .setTrustAll(trustAll)
                    .setKeepAlive(true)
                    .setMaxPoolSize(maxPoolSize);
            port.ifPresent(cfg::setPort);
            username.ifPresent(cfg::setUsername);
            password.ifPresent(cfg::setPassword);
            authMethods.ifPresent(cfg::setAuthMethods);
            ownHostName.ifPresent(cfg::setOwnHostname);
            cfg.setIdleTimeout((int) idleTimeout.toMillis());
            cfg.setIdleTimeoutUnit(TimeUnit.MILLISECONDS);
            client = MailClient.create(vertx, cfg);
        }
        return client;
    }

    @Override
    public void sendMail(List<String> to, String subject, String body, List<File> attachments) throws Exception {
        if (isMock()) {
            List<Mail> mails = new ArrayList<>();
            for (String recipient : to) {
                Mail mail = Mail.withText(recipient, subject, body);
                for (File attachment : attachments) {
                    mail.addAttachment(attachment.getName(), attachment, Files.probeContentType(attachment.toPath()));
                }
                mails.add(mail);
            }
            mailer.send(mails.toArray(new Mail[mails.size()]));
            return;
        }
        if (from.isEmpty()) { // host has a default (localhost), the sender has none
            throw new IllegalStateException("No mail server is set up (quarkus.mailer.host, quarkus.mailer.from)");
        }
        List<MailAttachment> mailAttachments = new ArrayList<>();
        for (File attachment : attachments) {
            mailAttachments.add(MailAttachment.create()
                    .setName(attachment.getName())
                    .setContentType(Files.probeContentType(attachment.toPath()))
                    .setData(Buffer.buffer(Files.readAllBytes(attachment.toPath()))));
        }
        for (String recipient : to) {
            MailMessage message = new MailMessage()
                    .setFrom(from.get())
                    .setTo(recipient)
                    .setSubject(subject)
                    .setText(body)
                    .setAttachment(mailAttachments);
            client().sendMail(message).toCompletionStage().toCompletableFuture()
                    .get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @PreDestroy
    synchronized void close() {
        if (client != null) {
            client.close();
        }
    }
}
