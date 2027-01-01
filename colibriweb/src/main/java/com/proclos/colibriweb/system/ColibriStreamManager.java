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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.h2.util.IOUtils;

import com.proclos.etl.core.execution.IStreamManager;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

@ApplicationScoped
@Named("colibriStreamManager")
public class ColibriStreamManager implements IStreamManager {

	private static final Logger log = LogManager.getLogger(ColibriStreamManager.class);

    private final ExecutorService ioExecutor = Executors.newVirtualThreadPerTaskExecutor();

    // Internal holder to pair matching pipe ends
    private static class PipePair {
        final PipedOutputStream out = new PipedOutputStream();
        final PipedInputStream in;

        PipePair() {
            try {
                // Pre-connect both stream ends eagerly
                this.in = new PipedInputStream(this.out);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to initialize pipe buffers", e);
            }
        }
    }

    private final Map<String, PipePair> registry = new ConcurrentHashMap<>();

    /**
     * Obtains the writable output end of a named pipe. Creates the pipe connection if it does not yet exist.
     */
    public PipedOutputStream getPublisherStream(String pipeName) {
        return registry.computeIfAbsent(pipeName, k -> new PipePair()).out;
    }

    /**
     * Obtains the readable input end of a named pipe. Creates the pipe connection if it does not yet exist.
     */
    public PipedInputStream getConsumerStream(String pipeName) {
        return registry.computeIfAbsent(pipeName, k -> new PipePair()).in;
    }

    /**
     * Nimmt einen externen InputStream und streamt ihn asynchron in die Named Pipe. Schließt nach der Übertragung automatisch beide Quell- und Ziel-Streams.
     */
    public Future<Void> pipeFrom(String pipeName, InputStream sourceStream) {
        PipedOutputStream pipeOut = getPublisherStream(pipeName);

        return ioExecutor.submit(() -> {
            // Nutzt try-with-resources, um automatischen Close auf beiden Enden zu garantieren
            try (sourceStream; pipeOut) {
                IOUtils.copy(sourceStream, pipeOut);
            } catch (IOException e) {
                log.warn("Stream transfer of " + pipeName + " failed: " + e.getMessage(), e);
            } finally {
                unregister(pipeName);
            }
            return null;
        });
    }

    /**
     * Cleans up the map entry once the streams are closed.
     */
    public void unregister(String pipeName) {
        registry.remove(pipeName);
    }
}
