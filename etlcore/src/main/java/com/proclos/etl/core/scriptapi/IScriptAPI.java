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

import java.util.Map;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.IComponent;

public interface IScriptAPI {

	public boolean isUsable(IComponent component);

	public String getExtensionPoint();

	public void setAPIDescriptor(ComponentDescriptor descriptor);

	public void setProperties(Map<String, Object> properties);

	public String[] getDefaultImports();

	public void close();

}
