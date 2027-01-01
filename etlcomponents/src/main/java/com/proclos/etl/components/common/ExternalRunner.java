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

package com.proclos.etl.components.common;

import java.util.ArrayList;
import java.util.Properties;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.auth.Authenticator;
import com.proclos.etl.core.config.auth.Authenticator.Permission;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.util.NamingUtil;

public class ExternalRunner {
    private Locator externalLocator;
    private IContext context;

    public ExternalRunner(Locator externalLocator, IContext context) {
        this.externalLocator = externalLocator;
        this.context = context;
    }

    private void checkPermissions() throws ComponentRuntimeException {
        Properties properties = new Properties();
        String username = context.getState().getUserName();
        properties.setProperty(NamingUtil.username, username);
        if (!Authenticator.getInstance().authenticate(Permission.EXECUTE, externalLocator, context.getState().getUserName())) {
            throw new ComponentRuntimeException("Access denied to " + externalLocator + ". Contact your adminstrator to recieve access.");
        }
    }

    public Execution getExecution(Properties externalVariables, Properties ownVariables) throws ComponentRuntimeException {
        Execution execution = null;
        checkPermissions();
        IContext tempContext = null;
        try {
            // check project
            ConfigManager.getInstance().checkComponent(externalLocator);
            // add external project definition to context cache
            tempContext = ContextManager.getInstance().provide(context, externalLocator.getRootName(), context.getState());
            // init job
            // check external context default variables
            IContext externalContext = ConfigManager.getInstance().getContext(externalLocator.getRootName(), IContext.defaultName);
            ArrayList<Object> keys = new ArrayList<Object>();
            keys.addAll(tempContext.getVariables().keySet());
            for (Object key : keys) {
                if (!key.toString().startsWith(NamingUtil.hiddenInternalPrefix()) && !key.toString().startsWith(NamingUtil.internalPrefix())) {
                    tempContext.getVariables().remove(key);
                }
            }
            for (Object key : externalContext.getVariables().keySet()) {
                if (!tempContext.getVariables().containsKey(key)) {
                    tempContext.getVariables().put(key, externalContext.getVariables().get(key));
                }
            }
            // create external job in context derived form tempContext
            externalLocator.setContext(tempContext.getName());
            execution = Executor.getInstance().createSubExecution(externalLocator, externalVariables, context.getState(), null);
            execution.getExecutionState().logSettings("Variables of external project", tempContext.getVariables(), ownVariables, false);
            return execution;
        } catch (Exception e) {
            throw new ComponentRuntimeException("Failed to create execution for external job " + externalLocator + ": " + e.getMessage(), e);
        }
    }

}
