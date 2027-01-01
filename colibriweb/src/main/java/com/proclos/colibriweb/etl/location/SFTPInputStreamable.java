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
import java.io.PipedInputStream;
import java.io.PipedOutputStream;


import net.schmizz.sshj.xfer.InMemoryDestFile;

public class SFTPInputStreamable extends InMemoryDestFile {
	
	private PipedInputStream in = new PipedInputStream();
	private PipedOutputStream out = new PipedOutputStream();
	
	public SFTPInputStreamable() throws RuntimeException {
		try {
			out.connect(in);
		}
		catch (Exception e) {
			throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	public PipedOutputStream getOutputStream() throws IOException {
		return out;
	}
	
	public PipedInputStream getInputStream() {
		return in;
	}

	@Override
	public long getLength() {
		return 1l; //we do not know it
	}

	@Override
	public OutputStream getOutputStream(boolean append) throws IOException {
		return out;
	}

}
