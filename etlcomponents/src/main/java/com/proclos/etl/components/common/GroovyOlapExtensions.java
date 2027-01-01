package com.proclos.etl.components.common;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.codehaus.groovy.reflection.CachedClass;
import org.codehaus.groovy.runtime.metaclass.MetaClassRegistryImpl;

import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.JocException;
import com.proclos.joc.OlapException;

import groovy.lang.GroovySystem;
import groovy.lang.MetaMethod;

/**
 * Methods ETL Groovy scripts call on OLAP objects that the JOC types themselves don't have. The scripts' dimensions used to
 * be etlcore's {@code TreeManager}, which had them; the drivers now hand out joc-core dimensions (JOC step 11), and JOC can't
 * know etlcore's {@link Row}. Registered as a Groovy extension module, so {@code olapDim.toRow(element, overrides)} keeps
 * working unchanged in every script.
 * <p>
 * Registered by code, not by a {@code META-INF/groovy} descriptor: Groovy scans that only with its own class loader, which in
 * dev mode doesn't see this module.
 */
public final class GroovyOlapExtensions {

	private static volatile boolean registered;

	private GroovyOlapExtensions() {
	}

	/** Registers the methods below with Groovy's meta class registry, once. */
	public static void register() {
		if (registered) {
			return;
		}
		synchronized (GroovyOlapExtensions.class) {
			if (registered) {
				return;
			}
			Properties module = new Properties();
			module.setProperty("moduleName", "colibri-olap-scripts");
			module.setProperty("moduleVersion", "1.0");
			module.setProperty("extensionClasses", GroovyOlapExtensions.class.getName());
			MetaClassRegistryImpl registry = (MetaClassRegistryImpl) GroovySystem.getMetaClassRegistry();
			Map<CachedClass, List<MetaMethod>> methods = new HashMap<>();
			registry.registerExtensionModuleFromProperties(module, GroovyOlapExtensions.class.getClassLoader(), methods);
			methods.forEach(CachedClass::addNewMopMethods);
			registered = true;
		}
	}

	/**
	 * The element as a row named after the dimension: one column per attribute of the dimension with the element's value,
	 * then {@code externals} (which win over attributes of the same name). Was {@code TreeManager.toRow}.
	 */
	public static Row toRow(IDimension self, IElement element, Map<String, Object> externals) throws JocException, OlapException {
		Row result = new Row();
		result.setName(self.getName());
		Map<String, Object> values = new HashMap<>();
		for (IAttribute a : self.getAttributes()) {
			values.put(a.getName(), element.getAttributeValue(a));
		}
		if (externals != null) {
			values.putAll(externals);
		}
		for (Map.Entry<String, Object> entry : values.entrySet()) {
			Column c = new Column(entry.getKey());
			c.setValue(entry.getValue());
			result.addColumn(c);
		}
		return result;
	}
}
