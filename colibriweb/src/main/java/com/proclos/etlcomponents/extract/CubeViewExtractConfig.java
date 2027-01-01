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

import java.util.Map;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;

public class CubeViewExtractConfig {
	public boolean ommitColumnHeader = false;
	public boolean ommitRowHeader = false;
	public View colibriView;
	public String cubeName;
	public Element viewDefinition;
	public String numberFormat;
	public String language;
	public ZeroSupMode zeroSuppression;
	public Map<String, String> filterOverride;

	public CubeViewExtractConfig() {
	}
}