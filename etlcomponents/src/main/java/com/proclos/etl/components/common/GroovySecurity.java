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
import java.util.List;

import org.codehaus.groovy.control.customizers.SecureASTCustomizer;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.config.auth.Authenticator;
import com.proclos.etl.core.config.persistence.ConfigPersistor;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.context.ContextFactory;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.PersistenceSelection;
import com.proclos.etl.core.scriptapi.APIExtender;
import com.proclos.etl.core.scriptapi.ScriptManager;
import com.proclos.etl.core.util.LookupCachingClassLoader;
import com.proclos.etl.core.olap.ConnectionManager;

public class GroovySecurity {

	public static List<String> externalDeniedList = new ArrayList<>();

	public static SecureASTCustomizer getSecureCustomizer() {
		SecureASTCustomizer sec = new SecureASTCustomizer();
		List<String> fc = new ArrayList<>(externalDeniedList);
		fc.add(System.class.getCanonicalName());
		fc.add(ConfigManager.class.getCanonicalName());
		fc.add(Authenticator.class.getCanonicalName());
		fc.add(StateManager.class.getCanonicalName());
		fc.add(DatastoreManager.class.getCanonicalName());
		fc.add(ComponentFactory.class.getCanonicalName());
		fc.add(ConfigPersistor.class.getCanonicalName());
		fc.add(Settings.class.getCanonicalName());
		fc.add(InternalConnectionManager.class.getCanonicalName());
		fc.add(ContextFactory.class.getCanonicalName());
		fc.add(ContextManager.class.getCanonicalName());
		fc.add(Executor.class.getCanonicalName());
		fc.add(APIExtender.class.getCanonicalName());
		fc.add(ScriptManager.class.getCanonicalName());
		fc.add(LookupCachingClassLoader.class.getCanonicalName());
		fc.add(ConnectionManager.class.getCanonicalName());
		fc.add(PersistenceSelection.class.getCanonicalName());
		sec.setDisallowedStaticImports(fc);
		sec.setDisallowedImports(fc);
		sec.setIndirectImportCheckEnabled(true);
		return sec;
	}

}
