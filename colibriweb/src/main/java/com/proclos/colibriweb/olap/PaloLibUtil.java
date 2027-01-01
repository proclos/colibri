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

package com.proclos.colibriweb.olap;

import java.util.regex.Pattern;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.connection.ConnectionConfigurator;
import com.proclos.joc.OlapException;
import com.proclos.joc.JocException;
import com.proclos.joc.ICellLoadContext;
import com.proclos.joc.IConnection;
import com.proclos.joc.IConnectionConfiguration;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.core.CellLoadContext;
import com.proclos.joc.ClientInfo;
import com.proclos.etl.core.olap.OlapConnectionConfiguration;
import com.proclos.etl.core.olap.ConnectionManager;

/**
 *
 * @author chris
 */
public class PaloLibUtil {

	public static String checkRights(String value, boolean needsChange) {
		if ("S".equalsIgnoreCase(value) && needsChange)
			return "D";
		return value;
	}

	public static final Double convertNumber(String str, char thsep, char dec) {
		try {
			StringBuffer buf = new StringBuffer();
			for (char c : str.toCharArray()) {
				if (c == thsep) {
					continue;
				} else if (c == dec) {
					buf.append(".");
					continue;
				}
				buf.append(c);
			}
			return Double.parseDouble(buf.toString());
		} catch (Throwable t) {
			throw new JocException("Error converting '" + str + "' to a number.");
		}
	}

	public static final boolean copyCell(ICube cube, IElement[] src, IElement[] dest) { // TODO implement real copy like
		try {
			Object value = cube.getCell(src).getValue();
			setData(cube, dest, value, ICube.SplashMode.SPLASH_DEFAULT);
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	public static Object getData(ICube cube, String[] coords) {
		return cube.getCell(getElements(cube, coords)).getValue();
	}

	public static int getElementDepth(IElement element) {
		int depth = 0;
		for (IElement parent : element.getParents()) {
			depth = Math.max(depth, getElementDepth(parent) + 1);
		}
		return depth;
	}

	public static IElement[] getElements(ICube cube, String[] coords) {
		IElement[] path = new IElement[coords.length];
		IDimension[] dims = cube.getDimensions();
		for (int i = 0; i < coords.length; i++) {
			path[i] = dims[i].getElementByName(coords[i]);
		}
		return path;
	}

	public static long hash(String string) {
		long h = 1125899906842597L; // prime
		int len = string.length();

		for (int i = 0; i < len; i++) {
			h = 31 * h + string.charAt(i);
		}
		return h;
	}

	private static final IElement[] parseCopyLikeParameter(ICube cube, String params) {
		try {
			String[] tokens = params.split(";");
			IDimension[] dimensions = cube.getDimensions();
			IElement[] coords = new IElement[dimensions.length];
			for (int i = 0; i < dimensions.length; i++) {
				coords[i] = null;
			}

			for (String t : tokens) {
				t = t.trim();
				int index;
				if ((index = t.indexOf(":")) != -1) {
					String dimName = t.substring(0, index);
					String elementName = t.substring(index + 1);
					IDimension d = cube.getDimensionByName(dimName);
					if (d == null)
						throw new JocException("Dimension '" + dimName + "' does not exist in cube '" + cube.getName() + "'.");
					boolean found = false;
					for (int i = 0; i < dimensions.length; i++) {
						if (dimensions[i].equals(d)) {
							coords[i] = d.getElementByName(elementName);
							if (coords[i] != null) {
								found = true;
							}
							break;
						}
					}
					if (!found)
						throw new JocException("Element '" + elementName + "' does not exist in dimension '" + dimName + "'.");
				} else {
					boolean found = false;
					for (int i = 0; i < dimensions.length; i++) {
						IElement e = dimensions[i].getElementByName(t);
						if (e != null) {
							if (found)
								throw new JocException("Element name '" + t + "' is ambiguous. Add a dimension name to disambiguate.");
							coords[i] = e;
							found = true;
						}
					}
					if (!found)
						throw new JocException("Unknown element '" + t + "'.");
				}
			}

			return coords;
		} catch (OlapException e) {
			throw new JocException(e.getDescription() + ", " + e.getReason());
		} catch (JocException e) {
			throw e;
		} catch (Throwable t) {
			throw new JocException("Error parsing copy/like parameters in '" + params + "'.");
		}
	}

	public static void setData(ICube cube, IElement[] coords, Object value, ICube.SplashMode splashMode) {
		ICellLoadContext context = new CellLoadContext(splashMode, 1, false, true);
		cube.loadCells(new IElement[][] { coords }, new Object[] { value }, context, null);
	}

	public static void setData(ICube cube, String[] coords, Object value) {
		setData(cube, coords, value, ICube.SplashMode.SPLASH_NOSPLASHING);
	}

	public static void setData(ICube cube, String[] coords, Object value, ICube.SplashMode splashMode) {
		setData(cube, getElements(cube, coords), value, splashMode);
	}

	public static final boolean setInput(ICube cube, IElement[] coordinate, Object input, char thousandSeparator, char decimalPoint) {
		if (input == null)
			return false;

		// Are we in a text cell?
		for (IElement e : coordinate) {
			if (e.getType() == IElement.ElementType.ELEMENT_STRING) {
				// Yes, so just set the input.
				setData(cube, coordinate, input, ICube.SplashMode.SPLASH_NOSPLASHING);
				return true;
			}
		}

		// Trim input:
		String textInput = input.toString().trim();

		// Look for splash characters:
		if (textInput.startsWith("#")) {
			if (textInput.endsWith("%")) {
				double newVal = convertNumber(textInput.substring(1, textInput.length() - 1), thousandSeparator, decimalPoint);
				double oldValue = (Double) cube.getCell(coordinate).getValue();
				newVal = oldValue * (1 + (newVal / 100));
				setData(cube, coordinate, newVal, ICube.SplashMode.SPLASH_DEFAULT);
			} else {
				setData(cube, coordinate, convertNumber(textInput.substring(1), thousandSeparator, decimalPoint), ICube.SplashMode.SPLASH_DEFAULT);
			}
		} else if (textInput.startsWith("!!")) {
			setData(cube, coordinate, convertNumber(textInput.substring(2), thousandSeparator, decimalPoint), ICube.SplashMode.SPLASH_ADD);
		} else if (textInput.startsWith("!")) {
			setData(cube, coordinate, convertNumber(textInput.substring(1), thousandSeparator, decimalPoint), ICube.SplashMode.SPLASH_SET);
		} else {
			// No splashing. Look for copy/like:
			String temp = textInput.toLowerCase();
			int index;
			if (temp.startsWith("copy") && temp.length() > 5) {
				IElement[] source = parseCopyLikeParameter(cube, textInput.substring(5));
				for (int i = 0; i < source.length; i++) {
					if (source[i] == null) {
						source[i] = coordinate[i];
					}
				}
				return copyCell(cube, source, coordinate);
			} else if ((index = temp.indexOf("like")) != -1 && (index + 5) < temp.length()) {
				IElement[] source = parseCopyLikeParameter(cube, textInput.substring(index + 5));
				for (int i = 0; i < source.length; i++) {
					if (source[i] == null) {
						source[i] = coordinate[i];
					}
				}
				// String valText = textInput.substring(0, index).trim();
				// TODO
				return copyCell(cube, source, coordinate);
			} else {
				// No copy/like, just set the data:
				setData(cube, coordinate, convertNumber(textInput, thousandSeparator, decimalPoint), ICube.SplashMode.SPLASH_NOSPLASHING);
			}
		}

		return true;
	}

	public static String[] stringPathToStringArray(String path) {
		return path.split(Pattern.quote(String.valueOf(getPathSeparator())));
	}

	public static String pathArrayToString(String[] path) {
		if (path != null && path.length > 0) {
			StringBuilder result = new StringBuilder();
			result.append(path[0]);
			for (int i = 1; i < path.length; i++) {
				result.append(getPathSeparator());
				result.append(path[i]);
			}

			return result.toString();
		}
		return new String("");
	}

	public static IConnection getPaloConnectionInstance(ConnectionConfigurator c) throws ConfigurationException {
		IConnectionConfiguration cc = new OlapConnectionConfiguration();
		cc.setHost(c.getHost());
		cc.setPort(c.getPort());
		cc.setUsername(c.getUser());
		cc.setPassword(c.getPassword());
		cc.setTimeout(c.getTimeout() * 1000);
		cc.setSslPreferred(false);
		cc.setClientInfo(new ClientInfo("Jedox ETL", "connection " + c.getName() + " in " + c.getLocator().getRootName()));
		return ConnectionManager.getInstance().getConnection(cc);
	}

	public static String getChildPath(String parentPath, IElement child) {
		StringBuilder b = new StringBuilder();
		b.append(parentPath);
		b.append(getPathSeparator());
		b.append(child.getName());
		return b.toString();
	}

	public static char getPathSeparator() {
		return '\\';
	}

}
