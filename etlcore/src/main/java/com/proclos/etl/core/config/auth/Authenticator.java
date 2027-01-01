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

package com.proclos.etl.core.config.auth;

public class Authenticator {

	private static IAuthenticator instance = new MockAuthenticator();

	public enum Permission {
		READ, WRITE, EXECUTE, DELETE
	}

	public static IAuthenticator getInstance() {
		return instance;
	}

	public static void setInstance(IAuthenticator authenticator) {
		if (instance instanceof MockAuthenticator) { // do not allow disable once set
			instance = authenticator;
		}
	}

}
