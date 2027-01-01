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

package com.proclos.colibriweb.olap;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ElementAccess;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

/**
 * Application-wide record of when each dimension's dynamic elements last changed, so every
 * session's {@link DynamicElementCache} can notice changes made elsewhere -- in another user's
 * JSF session, through the REST API, by an import. Before, a change only cleared the cache of the
 * session that made it; other open sessions kept serving the old trees until they ended.
 * <p>
 * Also the JPA entity listener feeding it ({@code @EntityListeners} on {@link DynamicElement}
 * and {@link ElementAccess}): a change is recorded when its transaction <i>commits</i>, so no
 * session can recalculate from the old committed state after the change was recorded and keep
 * that. Changes are stamped with a global sequence number; a cache entry older than its
 * dimension's last change is recalculated on next use. Rolled-back changes are not recorded.
 */
public class DynamicElementChanges {

    private static final Logger log = LogManager.getLogger(DynamicElementChanges.class);
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final ConcurrentMap<String, Long> LAST_CHANGE = new ConcurrentHashMap<>();

    /** Current sequence value -- stamp a cache entry with this <i>before</i> reading what it caches. */
    public static long now() {
        return SEQUENCE.get();
    }

    /** Whether the dimension (cache key) changed after {@code stamp}. */
    public static boolean changedSince(String dimensionKey, long stamp) {
        Long last = LAST_CHANGE.get(dimensionKey);
        return last != null && last > stamp;
    }

    public static void touch(String dimensionKey) {
        long stamp = SEQUENCE.incrementAndGet();
        LAST_CHANGE.put(dimensionKey, stamp);
        log.debug("Dynamic elements of " + dimensionKey + " changed (stamp " + stamp + "); caches will recalculate");
    }

    // --- entity listener --------------------------------------------------

    @PostPersist
    @PostUpdate
    @PostRemove
    void changed(Object entity) {
        String key = dimensionKey(entity);
        if (key != null) {
            touchAfterCommit(key);
        }
    }

    private static String dimensionKey(Object entity) {
        DynamicElement de = null;
        if (entity instanceof DynamicElement e) {
            de = e;
        } else if (entity instanceof ElementAccess ea) {
            de = ea.getElement(); // null for DimensionAccess rows, which this cache doesn't hold
        }
        if (de == null || de.getDimension() == null || de.getDimension().getConnection() == null) {
            return null;
        }
        return de.getDimension().getDynCacheKey(); // computed now: the session may be gone after commit
    }

    public static void touchAfterCommit(String key) {
        try (InstanceHandle<TransactionSynchronizationRegistry> handle = Arc.container().instance(TransactionSynchronizationRegistry.class)) {
            TransactionSynchronizationRegistry registry = handle.isAvailable() ? handle.get() : null;
            if (registry != null && registry.getTransactionStatus() == Status.STATUS_ACTIVE) {
                registry.registerInterposedSynchronization(new Synchronization() {
                    @Override
                    public void beforeCompletion() {
                    }

                    @Override
                    public void afterCompletion(int status) {
                        if (status == Status.STATUS_COMMITTED) {
                            touch(key);
                        }
                    }
                });
                return;
            }
        }
        touch(key); // no transaction to wait for
    }
}
