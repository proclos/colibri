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

package com.proclos.colibriweb.system.migration;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.colibriweb.system.IMigration;

import jakarta.persistence.EntityManager;

public class M25 implements IMigration {

	private static final Logger log = LogManager.getLogger(M25.class);

    @Override
    public boolean migrate(EntityManager manager) {
        try {
            manager.createNativeQuery("alter table colibrigroup alter column immutable drop not null;");
            manager.createNativeQuery("alter table colibrigroup add column if not exists demo boolean default false").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists unrestricted boolean default false").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists vouchertenant varchar(255)").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists tenant varchar(255)").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists externalid varchar(255)").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists type varchar(255)").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists accessanalytics boolean default true").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists accessevents boolean default true").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists accessbillings boolean default false").executeUpdate();
            manager.createNativeQuery("alter table colibrigroup add column if not exists accessprofile boolean default true").executeUpdate();

            manager.createNativeQuery(
                    "insert into colibrigroup (" +
                            "id, active, creationdate, modificationdate, creator_id, modificator_id, version, " +
                            "name, label, description, sortorder, immutable, " +
                            "demo, unrestricted, vouchertenant, tenant, externalid, type, " +
                            "accessanalytics, accessevents, accessbillings, accessprofile" +
                            ") " +
                            "select " +
                            "p.id, p.active, p.creationdate, p.modificationdate, p.creator_id, p.modificator_id, p.version, " +
                            "p.name, p.label, p.description, p.sortorder, false, " +
                            "coalesce(p.demo, false), coalesce(p.unrestricted, false), p.vouchertenant, p.tenant, p.externalid, cast(p.type as varchar), " +
                            "coalesce(p.accessanalytics, true), coalesce(p.accessevents, true), coalesce(p.accessbillings, false), coalesce(p.accessprofile, true)" +
                            "from producer p " +
                            "on conflict (id) do update set " +
                            "active = excluded.active, " +
                            "modificationdate = excluded.modificationdate, " +
                            "modificator_id = excluded.modificator_id, " +
                            "version = excluded.version, " +
                            "name = excluded.name, " +
                            "label = excluded.label, " +
                            "description = excluded.description, " +
                            "sortorder = excluded.sortorder, " +
                            "immutable = false, " +
                            "demo = excluded.demo, " +
                            "unrestricted = excluded.unrestricted, " +
                            "vouchertenant = excluded.vouchertenant, " +
                            "tenant = excluded.tenant, " +
                            "externalid = excluded.externalid, " +
                            "type = excluded.type, " +
                            "accessanalytics = excluded.accessanalytics, " +
                            "accessevents = excluded.accessevents, " +
                            "accessbillings = excluded.accessbillings, " +
                            "accessprofile = excluded.accessprofile")
                    .executeUpdate();

            manager.createNativeQuery("alter table if exists producercompany_producer drop constraint if exists fkf2mnpn3a6gu6gouqhxf2nlafy").executeUpdate();
            manager.createNativeQuery("delete from producercompany_producer pcp where not exists (select 1 from colibrigroup cg where cg.id = pcp.producers_id)").executeUpdate();

            manager.createNativeQuery(
                    "select setval(pg_get_serial_sequence('colibrigroup', 'id'), coalesce((select max(id) from colibrigroup), 1), true)")
                    .getSingleResult();
            manager.createNativeQuery(" alter table if exists producercompany_producer add constraint FKf2mnpn3a6gu6gouqhxf2nlafy foreign key (producers_id) references colibrigroup").executeUpdate();
            manager.createNativeQuery("drop table producer cascade").executeUpdate();

            return true;
        } catch (Exception e) {
            log.error("Migration M25 failed: " + Errors.describe(e), e);
            return false;
        }
    }
}
