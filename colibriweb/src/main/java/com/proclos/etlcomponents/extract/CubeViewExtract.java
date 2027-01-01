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

package com.proclos.etlcomponents.extract;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.XMLUtil;

public class CubeViewExtract extends TableSource implements IExtract {
	private CubeViewExtractConfig data = new CubeViewExtractConfig();

	public CubeViewExtract() {
		setConfigurator(new CubeViewConfigurator());
	}

	public CubeViewConfigurator getConfigurator() {
		return (CubeViewConfigurator) super.getConfigurator();
	}

	public IOLAPConnection getConnection() throws ComponentRuntimeException {
		try {
			return data.colibriView.getConnection().getEtlOlapConnection();
		} catch (ComponentRuntimeException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor p = initProcessor(new ViewProcessor(data, data.colibriView.getCreator()), Facets.INPUT); // use with user rights of creator
		p.setLastRow(size);
		return p;
	}

	public void init() throws InitializationException {
		super.init();
		try {
			data.ommitColumnHeader = getConfigurator().ommitColumnHeader();
			data.ommitRowHeader = getConfigurator().ommitRowHeader();
			data.colibriView = getConfigurator().getColibriView();
			data.cubeName = data.colibriView.getType();
			data.viewDefinition = XMLUtil.stringTojdom(data.colibriView.getComponentXML());
			data.numberFormat = getConfigurator().getNumberFormat();
			data.zeroSuppression = data.colibriView.getZeroSupMode();
			data.filterOverride = getConfigurator().getFilterMap();
			data.language = getConfigurator().getLanguage();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
