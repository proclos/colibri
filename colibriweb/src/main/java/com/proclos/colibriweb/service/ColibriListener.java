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

package com.proclos.colibriweb.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.olap.OlapReadRegistry;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;

public class ColibriListener implements ServletContextListener, HttpSessionListener  
{  
	private static Logger log = LogManager.getLogger(ColibriListener.class);
	
	
	/**
	 * Unregister all JDBC drivers to prevent Tomcat log messages on shutdown indicating a memory leak
	 */
	
    @Override
	public void contextInitialized(ServletContextEvent event)  
    {  
    }  
   
    @Override
	public void contextDestroyed(ServletContextEvent event)  
    {  
    }

	@Override
	public void sessionCreated(HttpSessionEvent se) {
		// nothing to do
	}

	@Override
	public void sessionDestroyed(HttpSessionEvent se) {
		HttpSessionManager.getInstance().removeSession(se.getSession().getId());
		OlapReadRegistry.getInstance().cancelSession(se.getSession().getId(), OlapReadRegistry.BY_SESSION_END);
		try {
			io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.plan.PlanService.class).get().sessionEnded(se.getSession().getId());
		} catch (Exception e) {
			// no planning service (shutting down): the sessions are committed there
		}
	}
}  
