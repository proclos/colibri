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
package com.proclos.colibriweb.rest.olap;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;

import com.proclos.colibriweb.service.StreamResultDescriptor;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.util.Downloads;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

/**
 * Backup and restore of OLAP data by the locator {@link SyncUtil} understands: project.connections.name for the
 * database of a project's connection, a plain name for a database of the shared OLAP connection. The backup file
 * SyncUtil writes is read into the answer and deleted.
 */
final class OlapBackups {

    private OlapBackups() {
    }

    static Response backup(OlapRestSupport support, String locator, String filename) {
        StreamResultDescriptor d;
        try {
            d = new SyncUtil(support.em(), support.currentUser()).getOlapBackup(locator);
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Backup of " + locator + " failed: " + rootMessage(e), e);
        }
        if (d == null || !Boolean.TRUE.equals(d.getValid()) || d.getFilename() == null) {
            throw OlapApiException.olapUnavailable("Backup of " + locator + " failed: " + (d != null ? d.getErrorMessage() : "no backup"), null);
        }
        File file = new File(d.getFilename());
        try {
            byte[] data = Files.readAllBytes(file.toPath());
            return Response.ok(data, "application/zip").header("Content-Disposition", Downloads.attachment(filename.replace(" ", "") + ".zip")).build();
        } catch (Exception e) {
            throw new OlapApiException(Status.INTERNAL_SERVER_ERROR, "The backup file cannot be read: " + e.getMessage(), e);
        } finally {
            file.delete();
        }
    }

    static void restore(OlapRestSupport support, String locator, byte[] data) {
        if (data == null || data.length == 0) {
            throw OlapApiException.badRequest("the backup is required");
        }
        try (var input = new ByteArrayInputStream(data)) {
            if (!new SyncUtil(support.em(), support.currentUser()).restoreOlapBackup(locator, input)) {
                throw OlapApiException.conflict("Restore of " + locator + " was refused");
            }
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Restore of " + locator + " failed: " + rootMessage(e), e);
        }
    }

    private static String rootMessage(Throwable e) {
        while (e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        return e.getMessage();
    }
}
