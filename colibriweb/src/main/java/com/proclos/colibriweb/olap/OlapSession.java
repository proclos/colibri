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

import java.io.Serializable;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Named;

@Unremovable
@Named("olapSession")
@SessionScoped
public class OlapSession implements Serializable {

	/**
	 * 
	 */
	private static final long serialVersionUID = 5329567326659265138L;

	protected DynamicElementCache dynCache = new DynamicElementCache();

	public static OlapSession instance() {
		InstanceHandle<OlapSession> beanHandle = Arc.container().instance(OlapSession.class);
		if (beanHandle.isAvailable()) {
			OlapSession instance = beanHandle.get();
			return instance;
		} else {
			throw new RuntimeException("No OlapSession available");
		}
	}

	public void clear() {
		dynCache.clear();
	}

	public DynamicElementCache getDynamicElementCache() {
		return dynCache;
	}

}
