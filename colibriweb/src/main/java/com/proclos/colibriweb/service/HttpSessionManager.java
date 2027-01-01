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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class HttpSessionManager {
	
	public class UserSession {
		private String name;
		private String id;
		private Date date;
		
		public String getName() {
			return name;
		}
		public void setName(String name) {
			this.name = name;
		}
		public String getId() {
			return id;
		}
		public void setId(String id) {
			this.id = id;
		}
		public Date getDate() {
			return date;
		}
		public void setDate(Date date) {
			this.date = date;
		}
	}
	
	private static final HttpSessionManager instance = new HttpSessionManager();
	// written on every session creation/destruction, read by the admin views -- concurrently
	private final Map<String,UserSession> registry = Collections.synchronizedMap(new LinkedHashMap<>());
	
	public static HttpSessionManager getInstance() {
		return instance;
	}
	
	/** Snapshot of the registered sessions, in registration order. */
	public List<UserSession> getSessions() {
		synchronized (registry) {
			return new ArrayList<>(registry.values());
		}
	}
	
	public void removeSession(String id) {
		registry.remove(id);
	}
	
	public UserSession addSession(String id, String name) {
		UserSession s = new UserSession();
		s.setId(id);
		s.setName(name);
		s.setDate(new Date());
		registry.put(id, s);
		return s;
	}

}
