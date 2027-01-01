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

package com.proclos.etlcomponents.load;

import com.proclos.etl.core.util.Errors;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Function;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.system.ColibriStateManager;
import com.proclos.colibriweb.util.EntityUtil;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.config.load.LoadConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.StringListProcessor;
import com.proclos.etl.core.util.TypeConversionUtil;

import jakarta.persistence.EntityManager;

public abstract class EntityLoad extends Load {

	private class MetadataConnection implements IConnection {

		@Override
		public void initialize() throws InitializationException {
		}

		@Override
		public IConfigurator getConfigurator() {
			return EntityLoad.this.getConfigurator();
		}

		@Override
		public IManager getManager(String type) {
			return null;
		}

		@Override
		public IManager[] getManagers() {
			return new IManager[0];
		}

		@Override
		public ArrayList<IComponent> getDependencies() {
			return new ArrayList<>();
		}

		@Override
		public ArrayList<IComponent> getDependencies(ArrayList<IComponent> list, boolean recursive) {
			return new ArrayList<>();
		}

		@Override
		public void setDirty() {
		}

		@Override
		public boolean isDirty(boolean checkDependencies) {
			return false;
		}

		@Override
		public void test() throws ComponentRuntimeException {
		}

		@Override
		public Element getComponentDescription() throws ConfigurationException {
			return EntityLoad.this.getComponentDescription();
		}

		@Override
		public void setConfigurator(IConfigurator configurator) {
		}

		@Override
		public IProcessor initProcessor(IProcessor processor, Facets facet) throws ComponentRuntimeException {
			return null;
		}

		@Override
		public ITreeProcessor initTreeProcessor(ITreeProcessor processor, Facets facet) throws ComponentRuntimeException {
			return null;
		}

		@Override
		public String getName() {
			return EntityLoad.this.getName();
		}

		@Override
		public Properties getParameter() {
			return EntityLoad.this.getParameter();
		}

		@Override
		public IContext getContext() {
			return EntityLoad.this.getContext();
		}

		@Override
		public String getContextName() {
			return EntityLoad.this.getContextName();
		}

		@Override
		public void setLocator(Locator locator, IContext locatable) {
		}

		@Override
		public Locator getLocator() {
			return EntityLoad.this.getLocator();
		}

		@Override
		public int compareTo(IComponent o) {
			return 0;
		}

		@Override
		public Object open() throws ComponentRuntimeException {
			return null;
		}

		@Override
		public void close() {

		}

		@Override
		public void setDriver(String driver) {
		}

		@Override
		public void setProtocol(String jdbc) {
		}

		@Override
		public String getEncoding() {
			return StandardCharsets.UTF_8.name();
		}

		@Override
		public String getDatabase() {
			return EntityLoad.this.getClazz().getName();
		}

		@Override
		public String getServerName() {
			return null;
		}

		@Override
		public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
			return EntityLoad.this.getMetadata(properties);
		}

		@Override
		public MetadataCriteria[] getMetadataCriterias() {
			return EntityLoad.this.getMetadataCriterias();
		}

		@Override
		public void keep(boolean keepOpen) {
		}

	}

	private static final Logger log = LogManager.getLogger(EntityLoad.class);

	public EntityLoad() {
		setConfigurator(new LoadConfigurator());
	}

	protected IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		StringListProcessor p = new StringListProcessor(Arrays.asList(new String[] { "Name", "Type" }));
		for (Field f : getClazz().getDeclaredFields()) {
			if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) && !Collection.class.isAssignableFrom(f.getType())
					&& !IBaseEntity.class.isAssignableFrom(f.getType())) {
				p.addData(Arrays.asList(new String[] { f.getName(), f.getType().getTypeName() }));
			}
		}
		return initProcessor(p, Facets.OUTPUT);
	}

	protected MetadataCriteria[] getMetadataCriterias() {
		MetadataCriteria[] crit = new MetadataCriteria[1];
		crit[0] = new MetadataCriteria("fields");
		return crit;
	}

	protected <T> T withEntityManager(Function<EntityManager, T> work) {
		ColibriStateManager stateManager = (ColibriStateManager) StateManager.getInstance();
		try {
			return stateManager.withEntityManager(work);
		} catch (ComponentRuntimeException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	public void executeLoad() {
		executeLoadInTransaction();
	}

	/**
	 * One load per entity class at a time, until its transaction is committed: two runs at once (a scheduled run and the
	 * company list's "import ETL") both missed a new key in their lookup and both inserted it, which left companies
	 * twice under one external id.
	 */
	private static final Map<Class<?>, Object> LOCKS = new java.util.concurrent.ConcurrentHashMap<>();

	private void executeLoadInTransaction() {
		synchronized (LOCKS.computeIfAbsent(getClazz(), c -> new Object())) {
			try {
				executeLoadLocked();
			} catch (Exception e) { // outside the transaction, which is rolled back: a load that breaks off changes nothing
				getContext().fail(log, "Error loading entity: " + Errors.describe(e), e);
			}
		}
	}

	private void executeLoadLocked() {
		withEntityManager(entityManager -> {
			try {
				IProcessor processor = getProcessor();
				Map<String, String> mapping = getMapping();
				Row current = processor.current();
				String keyColumn = null;
				for (String key : mapping.keySet()) { // do check on entity clazz
					String property = mapping.get(key);
					Field f = EntityUtil.getInstance().searchField(getClazz(), property);
					if (f == null) {
						throw new ComponentRuntimeException("Entity " + getClazz().getCanonicalName() + " does not have field " + property);
					} else {
						IColumn c = current.getColumn(key);
						if (c == null) {
							throw new ComponentRuntimeException("Column " + key + " does not exist in the source.");
						}
						c.setValueType(f.getType()); // ensure correct type conversion
					}
					if (property.equals(getKeyName())) {
						keyColumn = key;
					}
				}
				if (keyColumn == null) {
					throw new ComponentRuntimeException("Key " + getKeyName() + " must be mapped to input data.");
				}
				List<? extends IBaseEntity> entities = entityManager.createQuery("from " + getClazz().getName(), getClazz()).getResultList();
				Map<Object, IBaseEntity> lookup = new HashMap<>();
				Field keyField = EntityUtil.getInstance().getField(getClazz(), getKeyName());
				for (IBaseEntity e : entities) {
					Object key = EntityUtil.getInstance().invokeGetter(e, keyField);
					if (key != null) {
						lookup.put(key, e);
					}
				}
				List<IBaseEntity> activeEntities = new ArrayList<>();
				current = processor.next();
				while (current != null) {
					IBaseEntity entity = null;
					try {
						Row r = current;
						Object key = TypeConversionUtil.convert(r.getColumn(keyColumn));
						if (key != null && !key.toString().isBlank()) { // without a key it is no entity
							entity = lookup.get(key);
							if (entity == null) {
								entity = (IBaseEntity) getClazz().getConstructor().newInstance();
								EntityUtil.getInstance().invokeSetter(entity, keyField, key);
								entityManager.persist(entity);
								lookup.put(key, entity);
							}
							entity.setActive(true);
							for (IColumn c : r.getColumns()) {
								if (mapping.containsKey(c.getName()) && !getKeyName().equals(mapping.get(c.getName()))) {
									Field f = EntityUtil.getInstance().searchField(getClazz(), mapping.get(c.getName()));
									EntityUtil.getInstance().invokeSetter(entity, f, TypeConversionUtil.convert(c));
								}
							}
							activeEntities.add(entity);
						}
						current = processor.next();
					} catch (Exception e) {
						throw new ComponentRuntimeException("Failed to import entity: " + Errors.describe(e), e);
					}
				}
				if (Modes.UPDATE.equals(getMode())) {
					if (!activeEntities.isEmpty()) {// not deactivate all if result is empty.
						for (IBaseEntity entity : activeEntities) {
							lookup.remove(EntityUtil.getInstance().invokeGetter(entity, keyField));
						}
						for (IBaseEntity entity : lookup.values()) { // deactivate all non existent companies
							entity.setActive(false);
						}
					} else {
						log.warn("List of Companies is empty. Not doing anything");
					}
				}
				entityManager.flush();
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
			return null;
		});
	}

	protected abstract Class<? extends IBaseEntity> getClazz();

	protected abstract String getKeyName();

	protected Map<String, String> getMapping() {
		Map<String, String> mapping = new LinkedHashMap<String, String>();
		Element properties = getConfigurator().getXML().getChild("properties");
		if (properties != null) {
			List<Element> props = properties.getChildren();
			for (int i = 0; i < props.size(); i++) {
				Element property = props.get(i);
				String inputValue = property.getAttributeValue("input");
				String name = property.getAttributeValue("name");
				// If no name is given the input column is skipped
				if (name != null) {
					mapping.put(inputValue, property.getAttributeValue("name", inputValue));
				}
			}
		}
		return mapping;
	}

	public void init() throws InitializationException {
		super.init();
		setConnection(new MetadataConnection());
		if (EntityUtil.getInstance().searchField(getClazz(), getKeyName()) == null) {
			throw new InitializationException("Entity " + getClazz().getCanonicalName() + " does not have key field " + getKeyName());
		}
	}

}
