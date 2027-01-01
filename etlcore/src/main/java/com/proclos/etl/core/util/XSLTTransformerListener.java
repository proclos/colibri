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

package com.proclos.etl.core.util;

import javax.xml.transform.ErrorListener;
import javax.xml.transform.TransformerException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * @author khaddadin
 *
 */
public class XSLTTransformerListener implements ErrorListener {
	private final Logger log = LogManager.getLogger(XSLTTransformerListener.class);

	@Override
	public void warning(TransformerException exception) throws TransformerException {
		log.warn(exception.getMessage());

	}

	@Override
	public void error(TransformerException exception) throws TransformerException {
		log.error(exception.getMessage());

	}

	@Override
	public void fatalError(TransformerException exception) throws TransformerException {
		log.error(exception.getMessage());

	}
}
