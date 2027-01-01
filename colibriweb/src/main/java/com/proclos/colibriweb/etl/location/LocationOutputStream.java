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

package com.proclos.colibriweb.etl.location;

import java.io.IOException;
import java.io.OutputStream;

import org.apache.commons.io.output.ProxyOutputStream;

public class LocationOutputStream<T> extends ProxyOutputStream {
	
	private ILocationCallback<T> callback;
	private T callbackInfo;

	public LocationOutputStream(OutputStream proxy, ILocationCallback<T> callback, T callbackInfo) {
		super(proxy);
		this.callback = callback;
		this.callbackInfo = callbackInfo;
	}
	
	public void close() throws IOException {
		super.close();
		callback.writeDone(callbackInfo);
	}

}
