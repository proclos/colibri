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

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import com.proclos.etl.core.olap.ConnectionManager;

import io.quarkus.arc.Unremovable;
import io.quarkus.logging.Log;
import io.quarkus.runtime.Startup;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

@Unremovable
@ApplicationScoped
@Named
@Startup
public class CleanupRunner {

    @Inject
    private EntityManager manager;

    @Transactional(value = TxType.REQUIRES_NEW)
    @Scheduled(cron = "{colibri.cleanup.cron}")
    public void run() {
        // ExecutionInfo cleanup task
        try {
            List<Long> ids = manager
                    .createQuery("select id from ExecutionInfo where (modificationDate is null or modificationDate < :date) and status != 'statusRunning'",
                            Long.class)
                    .setParameter("date", LocalDate.now().minusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant()).getResultList();
            if (!ids.isEmpty()) {
                manager.createQuery("delete from ExecutionMessage where executionInfo.id in :id").setParameter("id", ids).executeUpdate();
                manager.createQuery("delete from ExecutionDetail where executionInfo.id in :id").setParameter("id", ids).executeUpdate();
                manager.createQuery("delete from ExecutionInfo where id in :id").setParameter("id", ids).executeUpdate();
            }
        } catch (Exception e) {
            Log.error("Failed to cleanup execution states:" + e.getMessage());
        } finally {
        }
        // OLAP connection cleanup task
        try {
            ConnectionManager.getInstance().cleanup(2160, 2160); // 36h in min
        } catch (Exception e) {
            Log.error("CleanupTask: " + e.getMessage());
        }
    }

}
