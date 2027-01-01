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

package com.proclos.etlcomponents.job;

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.job.IJob;
import com.proclos.etlcomponents.job.RemoteHandler.RemoteSession;

public class RemoteJob extends Component implements IJob {

	private static final Logger log = LogManager.getLogger(RemoteJob.class);

	public RemoteJob() {
		setConfigurator(new RemoteJobConfigurator());
	}

	public RemoteJobConfigurator getConfigurator() {
		return (RemoteJobConfigurator) super.getConfigurator();
	}

	private Locator getExternalLocator() {
		return getConfigurator().getLocators().get(0);
	}

	@Override
	public void execute() {
		if (isExecutable()) {
			RemoteSession session = null;
			RemoteHandler handler = new RemoteHandler(getConfigurator().getRemoteConfig(), log, getContext().getState());
			try {
				session = handler.init();
				handler.execute(getExternalLocator(), getContext().getState(), session, getConfigurator().getExternalVariables());
			} catch (Exception e) {
				getContext().fail(log, "Failed to run remote job " + getName() + ": " + Errors.describe(e), e);
			}
		}
	}

	@Override
	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	@Override
	public boolean isParallel() {
		return true;
	}

	@Override
	public boolean isExternal() {
		return true;
	}

}
