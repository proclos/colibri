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

package com.proclos.colibriweb.system.config;

import java.util.function.Consumer;

import com.google.common.base.Objects;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.system.Security;

import io.quarkus.arc.Unremovable;
import jakarta.faces.lifecycle.ClientWindowScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Unremovable
@Named("currentProject")
@ClientWindowScoped
public class CurrentProject {

	@Inject
	protected Security security;

	private Project project;
	private Connection connection;
	private Consumer<TransferableContext> contextChangeListener;

	public Consumer<TransferableContext> getContextChangeListener() {
		return contextChangeListener;
	}

	public void setContextChangeListener(Consumer<TransferableContext> contextChangeListener) {
		this.contextChangeListener = contextChangeListener;
	}

	protected void notifiyContextChange() {
		if (contextChangeListener != null) {
			contextChangeListener.accept(createContext());
			contextChangeListener = null; // only notify once. reset listener after first call
		}
	}

	public void setConnection(Connection connection) {
		if (connection != null && !security.hasPermission(connection, Security.VIEW)) {
			return;
		}
		this.connection = connection;
		notifiyContextChange();
	}

	public Connection getConnection() {
		return connection;
	}

	public Project getProject() {
		return project;
	}

	protected TransferableContext createContext() {
		TransferableContext context = new TransferableContext();
		context.setProject(getProject());
		context.setConnection(getConnection());
		return context;
	}

	public void setProject(Project project) {
		if (project != null && !security.hasPermission(project, Security.VIEW)) {
			return;
		}
		if (!Objects.equal(this.project, project)) {
			this.connection = null;
		}
		if (project == null || project.isNew()) {
			this.project = null;
		} else {
			this.project = project;
		}
		notifiyContextChange();
	}

}
