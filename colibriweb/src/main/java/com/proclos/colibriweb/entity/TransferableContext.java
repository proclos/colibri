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

package com.proclos.colibriweb.entity;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.ManagedDimension;

public class TransferableContext {

	private Project project;
	private Connection connection;
	private ManagedDimension dimension;

	public Project getProject() {
		return project;
	}

	public void setProject(Project project) {
		this.project = project;
	}

	public Connection getConnection() {
		return connection;
	}

	public void setConnection(Connection connection) {
		this.connection = connection;
	}

	public ManagedDimension getDimension() {
		return dimension;
	}

	public void setDimension(ManagedDimension dimension) {
		this.dimension = dimension;
	}

}
