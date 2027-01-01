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

package com.proclos.etl.core.source.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.DataChannel;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;

class DataChannelProcessorTest {

	/** An execution that ends without touching the channel must not leave its reader waiting for good. */
	@Test
	void aReaderEndsWhenTheProducerHasEndedWithoutTemplate() {
		Row columns = new Row();
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			try (DataChannelProcessor processor = new DataChannelProcessor(new DataChannel(), () -> true, () -> columns)) {
				processor.initialize();
				assertSame(columns, processor.current());
				assertNull(processor.next());
			}
		});
	}

	@Test
	void aMissingTemplateIsAnEmptyRow() {
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			try (DataChannelProcessor processor = new DataChannelProcessor(new DataChannel(), () -> true, () -> null)) {
				processor.initialize();
				assertEquals(0, processor.current().size());
			}
		});
	}

	/** A stream whose writer broke off fails its reader after the rows it got: it doesn't end as if all rows had come. */
	@Test
	void aFailedStreamFailsItsReaderAfterItsRows() {
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			DataChannel channel = new DataChannel();
			Row template = new Row();
			template.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode("id", null));
			Thread writer = Thread.ofVirtual().start(() -> {
				try {
					channel.setTemplate(template);
					channel.put(List.of("1"));
					channel.offerEnd("Failed to stream data from source Live: connection error", 1000);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			try (DataChannelProcessor processor = new DataChannelProcessor(channel)) {
				processor.initialize();
				assertEquals("1", processor.next().getColumn(0).getValueAsString());
				ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class, processor::next);
				assertInstanceOf(DataChannelProcessor.StreamFailedException.class, e.getCause());
				assertEquals("Failed to stream data from source Live: connection error", e.getCause().getMessage());
			}
			writer.join();
		});
	}

	/** A writer that ends stopped or failed doesn't wait for good for a reader that is gone. */
	@Test
	void theEndOfAStreamWithoutReaderGivesUp() {
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			DataChannel channel = new DataChannel();
			assertFalse(channel.offerTemplate(null, 100)); // nobody takes the template
			for (int i = 0; i < 1024; i++) {
				channel.put(List.of(String.valueOf(i))); // the rows a gone reader left in the channel
			}
			assertFalse(channel.offerEnd("failed", 100));
		});
	}
}
