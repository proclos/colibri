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

import org.w3c.dom.Document;

import com.proclos.etl.components.config.transform.XsltTransformConfigurator;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.xml.XMLDeNormalizer;
import com.proclos.etl.core.node.xml.XMLNormalizer;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.util.XSLTUtil;

public class XsltTransform extends TreeSource implements ITransform {

	private ITreeSource source;
	private String xslt;
	private XMLNormalizer normalizer;
	private XMLDeNormalizer denormalizer;

	public XsltTransform() {
		setConfigurator(new XsltTransformConfigurator());
	}

	public XsltTransformConfigurator getConfigurator() {
		return (XsltTransformConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public IOLAPConnection getConnection() throws ComponentRuntimeException {
		return null; // no connection needed.
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		if (xslt != null && !xslt.isEmpty()) {
			try {
				Document document = denormalizer.denormalize(source.generate().getManager());
				document = XSLTUtil.applyXslt(document, xslt);
				setTreeManager(normalizer.normalize(document));
			} catch (ComponentRuntimeException e) {
				throw new ComponentRuntimeException("Error in transform " + getName() + ": " + Errors.describe(e), e);
			}
		} else {
			setTreeManager(source.generate().getManager());
		}
		return initTreeProcessor(new TreeManagerProcessor(getTreeManager()), Facets.HIDDEN);
	}

	public void init() throws InitializationException {
		super.init();
		try {
			addManager(new SourceManager());
			source = getConfigurator().getSource();
			getSourceManager().add(source);
			xslt = getConfigurator().getXslt();
			normalizer = getConfigurator().getNormalizer();
			denormalizer = getConfigurator().getDenormalizer();

		} catch (Exception e) {
			throw new InitializationException("In transform " + getConfigurator().getName() + ": " + Errors.describe(e), e);
		}
	}

}
