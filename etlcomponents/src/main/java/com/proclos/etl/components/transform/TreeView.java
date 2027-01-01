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

import com.proclos.etl.core.util.Errors;

import java.util.Map;

import com.proclos.etl.components.config.transform.TreeViewConfigurator;
import com.proclos.etl.components.extract.DimensionExtract;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.joc.IDimension;

public class TreeView extends DimensionExtract implements ITransform {

	private ITreeSource source;
	private TreeManager dimension;
	private Map<String, Boolean> sorterDefinition;
	private boolean sortPositions;

	public TreeView() {
		setConfigurator(new TreeViewConfigurator());
	}

	public TreeViewConfigurator getConfigurator() {
		return (TreeViewConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public IOLAPConnection getConnection() throws ComponentRuntimeException {
		return null; // no connection needed.
	}

	protected IDimension getDimensionObj() throws ComponentRuntimeException {
		if (dimension == null) {
			dimension = new TreeManager(source.generate().getManager());
			if (!sorterDefinition.isEmpty()) {
				dimension.sort(sorterDefinition, sortPositions, true);
			}
		}
		return dimension;
	}

	protected ITreeSource getSource() {
		return source;
	}

	public void init() throws InitializationException {
		super.init();
		try {
			sorterDefinition = getConfigurator().getSorterDefintion();
			sortPositions = getConfigurator().isSortPositions();
			addManager(new SourceManager());
			source = getConfigurator().getSource();
			getSourceManager().add(source);
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}
