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

package com.proclos.etl.components.transform;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.proclos.etl.core.util.Errors;

import com.proclos.etl.components.config.transform.SQLConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.util.NamingUtil;

public class SQLTransform extends TableSource implements ITransform {

	private boolean persistent = false;
	private SourceManager sourceManager;

	public SQLTransform() {
		setConfigurator(new SQLConfigurator());
	}

	public SQLConfigurator getConfigurator() {
		return (SQLConfigurator) super.getConfigurator();
	}

	private String getPeristentSourceName(ISource source) throws ComponentRuntimeException {
		String escape = getInternalConnection(getLocator()).getIdentifierQuote();
		String innerQuery = source.getStore().getDefinition().getInnerQuery();
		return innerQuery == null ? source.getStore().getDefinition().getLocator().getPersistentName()
				: "(" + innerQuery + ") " + NamingUtil.escape(source.getStore().getDefinition().getLocator().getPersistentTable(), escape);
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		CacheTypes myCacheType = (persistent ? CacheTypes.disk : CacheTypes.memory);
		String database = null;
		ISource firstSource = (ISource) sourceManager.getFirst();
		String query = getQuerySource(); // a copy: the transform may be read again
		for (ISource s : sourceManager.getAll()) {
			s.setCaching(myCacheType);
			IProcessor p = initProcessor(s.getProcessor(0), Facets.INPUT);
			// source is cached now. check if it is available in common persistence
			String tableName = getPeristentSourceName(s);
			if (database == null) {
				database = s.getStore().getDefinition().getConnection().getDatabase();
			} else {
				if (!database.equals(s.getStore().getDefinition().getConnection().getDatabase())) {
					String sourceQuery = getPeristentSourceName(s);
					// link persistence and remap tablename
					tableName = firstSource.getStore().getPersistence().linkPersistence(firstSource, s, p, sourceQuery);
				}
			}
			// a name behind a dot is a column, also if a source has the same name
			query = query.replaceAll("(?<!\\.)" + Pattern.quote(escapeName(s.getName())), Matcher.quoteReplacement(tableName));
		}
		return initProcessor(firstSource.getStore().getProcessor(query, size), Facets.OUTPUT);
	}

	public void init() throws InitializationException {
		super.init();
		try {
			sourceManager = new SourceManager();
			sourceManager.addAll(getConfigurator().getSources());
			addManager(sourceManager);
			persistent = getConfigurator().isPersistent();
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}
