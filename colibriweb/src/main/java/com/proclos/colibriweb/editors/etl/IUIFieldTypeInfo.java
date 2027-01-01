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

package com.proclos.colibriweb.editors.etl;

public interface IUIFieldTypeInfo {

	public String getName();

	public boolean isRequired();

	public boolean isString();

	public boolean isInteger();

	public boolean isFloat();

	public boolean isEnum();

	public boolean isBoolean();

	public boolean isScript();

	public String getAnnotation();

	public boolean isMetadataField();

	public boolean isInputField();

	public boolean isSourceField();

	public boolean isConnectionField();

	public boolean isFunctionField();

	public boolean isNormalField();

	public String getTypeName();

	public String getScriptType();

	public boolean isVisible();

	public boolean isProjectField();

	public boolean isFileSelector();

	public boolean isFileListening();

	public String getSourceCategory();

	public String getConnectionCategory();

	public boolean hasCustomHandle();

	public String getDisplayName();
}
