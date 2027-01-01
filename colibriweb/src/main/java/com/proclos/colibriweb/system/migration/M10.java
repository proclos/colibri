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

import java.util.List;

import jakarta.persistence.EntityManager;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.system.IMigration;
import com.proclos.etl.core.util.XMLUtil;

public class M10 implements IMigration {

	private static final Logger log = LogManager.getLogger(M10.class);

	@Override
	public boolean migrate(EntityManager manager) {
		try {
			final String OLDTYPE = "Jedox";
			final String NEWTYPE = "Olap";
			List<Connection> connections = manager.createQuery("from Connection where type = :type", Connection.class).setParameter("type", OLDTYPE)
					.getResultList();
			for (Connection c : connections) {
				c.setType(NEWTYPE);
				Element xml = XMLUtil.stringTojdom(c.getComponentXML());
				xml.setAttribute("type", NEWTYPE);
				c.setComponentXML(XMLUtil.jdomToString(xml));
			}
			return true;
		} catch (Exception e) {
			log.error("Migration M10 failed: " + Errors.describe(e), e);
			return false;
		}
	}

}
