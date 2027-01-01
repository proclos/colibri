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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.transform.TableJoinConfigurator.Conditions;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.JoinDefinition;
import com.proclos.etl.components.config.transform.TableJoinConfigurator.Match;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.ISource.CacheTypes;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.SQLUtil;
import com.proclos.etl.core.util.Tuple;

public class PersistentJoin extends Processor {

	private JoinDefinition joinDefinition;
	private SourceManager sourceManager;
	private String escapeCharacter;
	private IComponent owner;
	private IProcessor persistenceProcessor;
	private int size;
	private Row leftRow;
	private Row rightRow;
	private IProcessor rightProcessor;
	private CacheTypes cacheType;
	private String database;
	private Map<ISource, String> tableNames = new HashMap<ISource, String>();
	private static final Logger log = LogManager.getLogger(PersistentJoin.class);

	public PersistentJoin(IComponent owner, JoinDefinition joinDefinition, SourceManager sourceManager, CacheTypes cacheType, int size)
			throws ComponentRuntimeException {
		this.owner = owner;
		this.joinDefinition = joinDefinition;
		this.sourceManager = sourceManager;
		this.cacheType = cacheType;
		this.size = size;
		ISource left = sourceManager.get(joinDefinition.getLeftSource());
		Tuple<IProcessor, Row> processorSetup = getSourceProcessor(left);
		IProcessor sourceProcessor = processorSetup.getFirst();
		setSourceProcessor(sourceProcessor);
		leftRow = processorSetup.getSecond();
	}

	private Tuple<IProcessor, Row> getSourceProcessor(ISource datasource) throws ComponentRuntimeException {
		datasource.setCaching(cacheType);
		IProcessor processor = owner.initProcessor(datasource.getProcessor(0), Facets.INPUT);
		// calculate row now: if we need to run the processor, it would be null
		Row row = processor.current();
		// CSCHW, 12.6.15: since we use different databases for different context, we have to check if databases match
		if (database == null) {
			escapeCharacter = datasource.getStore().getDefinition().getConnection().getIdentifierQuote();
			database = datasource.getStore().getDefinition().getConnection().getDatabase();
		} else {
			if (!database.equals(datasource.getStore().getDefinition().getConnection().getDatabase())) {
				ISource leftSource = sourceManager.get(joinDefinition.getLeftSource());
				String query = getPeristentSourceName(datasource);
				// link persistence and remap tablename to linked name
				tableNames.put(datasource, leftSource.getStore().getPersistence().linkPersistence(leftSource, datasource, processor, query));
			}
		}
		return new Tuple<IProcessor, Row>(processor, row);
	}

	private String resolveTableName(ISource source) throws ComponentRuntimeException {
		String tableName = tableNames.get(source);
		return tableName != null ? tableName : getPeristentSourceName(source);
	}

	private String resolveKey(String sourcename, String keyname, boolean constant, JoinDefinition joinDefinition) {
		if (!constant) {
			return getAlias(sourcename, joinDefinition) + "." + SQLUtil.quoteName(keyname, escapeCharacter);
		} else {
			return "'" + keyname.replace("'", "''") + "'";
		}
	}

	private String getCast(String name, boolean constant, IColumn column) {
		if (!constant) {
			if (column != null && String.class.equals(column.getValueType())) {
				return "TRIM(" + name + ") ";
			}
		}
		return name;
	}

	private String getJoinConditionExpression(JoinDefinition def, Row leftRow, Row rightRow) {
		StringBuffer result = new StringBuffer();
		int keys = 0;
		for (Match m : def.getMatches()) {
			if (keys > 0)
				result.append(" AND ");
			if (m.getCondition().equals(Conditions.EQ) || m.getCondition().equals(Conditions.NE)) {
				result.append(getCast(resolveKey(m.getLeftSource(), m.getLeftKey().getName(), m.getLeftKey().isConstant(), def), m.getLeftKey().isConstant(),
						leftRow.getColumn(m.getLeftKey().getName())) + m.getConditionOperator());
				result.append(getCast(resolveKey(m.getRightSource(), m.getRightKey().getName(), m.getRightKey().isConstant(), def),
						m.getRightKey().isConstant(), rightRow.getColumn(m.getRightKey().getName())));
			} else {
				result.append(resolveKey(m.getLeftSource(), m.getLeftKey().getName(), m.getLeftKey().isConstant(), def) + " " + m.getConditionOperator());
				result.append(resolveKey(m.getRightSource(), m.getRightKey().getName(), m.getRightKey().isConstant(), def));
			}
			keys++;
		}
		return result.toString();
	}

	private String getAlias(String name, JoinDefinition joinDefinition) {
		String side;
		if (name.equals(joinDefinition.getLeftSource()))
			side = "l";
		else
			side = "r";
		return "s" + side;
	}

	private String getPeristentSourceName(ISource source) throws ComponentRuntimeException {
		String innerQuery = source.getStore().getDefinition().getInnerQuery();
		return innerQuery == null ? source.getStore().getDefinition().getLocator().getPersistentName() : "(" + innerQuery + ")";
	}

	private String getJoinExpression(JoinDefinition joinDefinition, Row leftRow, Row rightRow) throws ComponentRuntimeException {
		StringBuffer result = new StringBuffer();
		// append initial source
		ISource baseSource = sourceManager.get(joinDefinition.getLeftSource());
		result.append(resolveTableName(baseSource) + " " + getAlias(joinDefinition.getLeftSource(), joinDefinition));
		result.append(" " + joinDefinition.getType() + " join ");
		result.append(resolveTableName(sourceManager.get(joinDefinition.getRightSource())) + " " + getAlias(joinDefinition.getRightSource(), joinDefinition));
		if (joinDefinition.getMatches().size() > 0) {
			result.append(" on ");
			result.append(getJoinConditionExpression(joinDefinition, leftRow, rightRow));
		}
		return result.toString();
	}

	private String getAliasForOutput(HashMap<String, Row> lookup, String name, JoinDefinition joinDefinition) {
		if (joinDefinition.getType().contains("inner") || joinDefinition.getType().contains("left outer")) {
			if (lookup.get(joinDefinition.getLeftSource()).containsColumn(name))
				return getAlias(joinDefinition.getLeftSource(), joinDefinition);
			else
				return getAlias(joinDefinition.getRightSource(), joinDefinition);
		} else {// right outer join
			if (lookup.get(joinDefinition.getRightSource()).containsColumn(name))
				return getAlias(joinDefinition.getRightSource(), joinDefinition);
			else
				return getAlias(joinDefinition.getLeftSource(), joinDefinition);
		}
	}

	private boolean isIdenticalMatch(String name, JoinDefinition joinDefinition) {
		for (Match m : joinDefinition.getMatches()) {
			if (name.equalsIgnoreCase(m.getLeftKey().getName()) && name.equalsIgnoreCase(m.getRightKey().getName()) && !m.getLeftKey().isConstant()
					&& !m.getRightKey().isConstant()) {
				return true;
			}
		}
		return false;
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		return (persistenceProcessor.next() != null);
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return persistenceProcessor.current();
	}

	protected String getJoinQuery(JoinDefinition joinDefinition) throws ComponentRuntimeException {
		HashMap<String, Row> lookup = new HashMap<String, Row>();
		Row columns = new Row();
		ISource left = sourceManager.get(joinDefinition.getLeftSource());
		lookup.put(left.getName(), leftRow);
		columns.addColumns(leftRow);
		ISource right = sourceManager.get(joinDefinition.getRightSource());
		if (rightProcessor == null) { // avoid multiple intialization on full join
			Tuple<IProcessor, Row> processorSetup = getSourceProcessor(right);
			rightProcessor = processorSetup.getFirst();
			rightRow = processorSetup.getSecond();
		}
		lookup.put(right.getName(), rightRow);
		for (IColumn c : rightRow.getColumns()) {
			// removal is implicit, because duplicate columns are not added below
			if (columns.containsColumn(c.getName()) && !isIdenticalMatch(c.getName(), joinDefinition))
				log.info("Removing column " + c.getName() + " of source " + right.getName() + " from joint result, because source " + left.getName()
						+ " already contains column with identical name.");
		}
		columns.addColumns(rightRow);
		List<String> fields = new ArrayList<String>();
		for (IColumn c : columns.getColumns()) {
			String prefix = getAliasForOutput(lookup, c.getName(), joinDefinition);
			fields.add(SQLUtil.prefixName(SQLUtil.quoteName(c.getName(), escapeCharacter), prefix));
		}
		String query = SQLUtil.buildQuery(getJoinExpression(joinDefinition, leftRow, rightRow), SQLUtil.enumNames(fields), "", "", "");
		log.debug("join query is: " + query);
		return query;
	}

	protected IProcessor getProcessor(String query) throws ComponentRuntimeException {
		log.debug("join query is: " + query);
		IProcessor result = sourceManager.get(joinDefinition.getLeftSource()).getStore().getProcessor(query, size);
		return result;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		if (!joinDefinition.getType().equalsIgnoreCase("full")) {
			persistenceProcessor = getProcessor(getJoinQuery(joinDefinition));
		} else {
			JoinDefinition leftOuter = joinDefinition.clone();
			leftOuter.setType("left outer");
			JoinDefinition rightOuter = joinDefinition.clone();
			rightOuter.setType("right outer");
			StringBuffer query = new StringBuffer();
			query.append("select * from (");
			query.append(getJoinQuery(leftOuter));
			Match match = joinDefinition.getMatches().stream().filter(m -> !m.getLeftKey().isConstant()).findFirst().orElse(null);
			if (match != null) { // from the right source only the rows without partner; UNION would also drop equal rows of a source
				query.append(" UNION ALL ");
				query.append(getJoinQuery(rightOuter));
				query.append(" where " + resolveKey(match.getLeftSource(), match.getLeftKey().getName(), false, joinDefinition) + " is null");
			} else {
				query.append(" UNION ");
				query.append(getJoinQuery(rightOuter));
			}
			query.append(") j");
			persistenceProcessor = getProcessor(query.toString());
		}
	}

	@Override
	protected void cleanUp() {

	}

}
