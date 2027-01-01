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

package com.proclos.etl.core.scriptapi;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.job.IJob;

public abstract class ScriptAPI implements IScriptAPI {

	protected static final Logger log = LogManager.getLogger(ScriptAPI.class);

	private ComponentDescriptor descriptor;
	protected Map<String, Object> apiProperties = new HashMap<String, Object>();
	private Map<Object, Object> map = new HashMap<Object, Object>();
	private String projectName;
	private IContext context;
	private IComponent component;

	@Override
	public String getExtensionPoint() {
		return descriptor.getParameters().getProperty("extensionPoint", descriptor.getName());
	}

	@Override
	public String[] getDefaultImports() {
		return descriptor.getParameters().getProperty("import", "").split(";");
	}

	@Override
	public void setAPIDescriptor(ComponentDescriptor descriptor) {
		this.descriptor = descriptor;
	}

	public void setProperties(Map<String, Object> properties) {
		this.apiProperties = properties;
	}

	/**
	 * sets a variable with a given value.
	 * 
	 * @param name  the name of the variable
	 * @param value the value of the variable.
	 */
	public void setProperty(@Scanable(type = ITypes.Managers.variables) String name, String value) {
		// set in shared api properties. This properties are not stored in the context, but rather used to create children contexts of the given component context
		apiProperties.put(name, value);
	}

	/**
	 * gets the value of a variable set via {@link #setProperty(String, String)} before
	 * 
	 * @param name the name of the variable
	 * @return the variable value
	 */
	public Object getProperty(@Scanable(type = ITypes.Managers.variables) String name) {
		Object result = apiProperties.get(name); // first look in (shared) api properties
		if (result == null)
			result = context.getVariables().get(name); // then look in context variables
		if (result == null)
			result = context.getParameter().get(name); // finally look in context parameters
		return result;
	}

	protected Properties getApiProperties() {
		Properties properties = new Properties();
		for (String key : apiProperties.keySet()) {
			Object value = apiProperties.get(key);
			if (value != null)
				properties.setProperty(key, value.toString());
		}
		return properties;
	}

	/**
	 * clears all variables set prior via {@link #setProperty(String, String)}
	 */
	public void clearProperties() {
		apiProperties.clear();
	}

	public boolean isUsable(IComponent component) {
		this.component = component;
		this.projectName = component.getLocator().getRootName();
		this.context = ((component instanceof IContext) ? (IContext) component : component.getContext());
		// usable for all types of components
		return true;
	}

	protected String getProjectName() {
		return projectName;
	}

	protected IContext getComponentContext() {
		return context;
	}

	/**
	 * For an error the script isn't told of by an exception: logs it and fails the run ({@link IContext#fail}). The script itself runs on;
	 * in a job with failStatus none also the steps it starts afterwards, and the run still ends as failed.
	 */
	protected void fail(String reason, Throwable cause) {
		if (context == null) {
			log.error(reason, cause);
			return;
		}
		context.fail(log, reason, cause);
		if (component instanceof IJob && context.getState() != null) {
			Execution.goesOnAfterStep(component, context.getState().getWarnings());
		}
	}

	public void setMapEntry(Object key, Object value) {
		map.put(key, value);
	}

	public Object getMapEntry(Object key) {
		return map.get(key);
	}

	public Object getMapEntry(Object key, Object entry) {
		Object result = map.get(key);
		return (result == null) ? entry : result;
	}

	public void close() {
		context = null;
		component = null;
		map.clear();
		apiProperties.clear();
		descriptor = null;
	}

}
