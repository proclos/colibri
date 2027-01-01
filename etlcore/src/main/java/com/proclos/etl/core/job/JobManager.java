/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.job;

import java.util.LinkedList;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Manager Class for {@link IJob Jobs}
 * 
 * @author Christian Schwarzinger
 *
 */
public class JobManager extends Manager {

	private LinkedList<IJob> jobs = new LinkedList<IJob>();

	/**
	 * Adds a job
	 */
	public IJob add(IComponent job) throws ComponentRuntimeException {
		if (job instanceof IComponent) {
			IJob old = (IJob) super.add(job);
			jobs.remove(old);
			jobs.add((IJob) job);
			return old;
		}
		throw new ComponentRuntimeException("Failed to add non Job Object.");
	}

	/**
	 * gets the job by name
	 */
	public IJob get(String name) {
		return (IJob) super.get(name);
	}

	/**
	 * gets all managed jobs
	 */
	public IJob[] getAll() {
		return jobs.toArray(new IJob[jobs.size()]);
	}

	/**
	 * removes a job
	 */
	public IJob remove(String name) {
		IJob job = (IJob) super.remove(name);
		if (job != null) {
			jobs.remove(job);
		}
		return job;
	}

	/**
	 * Adds a Job by receiving its configuration as xml, delegating the creating process to
	 * {@link ComponentFactory#createJob(String, com.proclos.etl.core.component.ILocatable, com.proclos.etl.core.context.IContext, Element)}
	 */
	public IJob add(Element config) throws CreationException, ComponentRuntimeException {
		String type = config.getAttributeValue("type");
		IJob job = ComponentFactory.getInstance().createJob(type, this, getContext(), config);
		add(job);
		return job;
	}

	public String getName() {
		return ITypes.Jobs;
	}

	public void clear() {
		super.clear();
		jobs.clear();
	}

}
