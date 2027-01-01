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
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;


import net.schmizz.sshj.xfer.InMemorySourceFile;

public class SFTPOutputStreamable extends InMemorySourceFile {
	
	private PipedInputStream in = new PipedInputStream();
	private PipedOutputStream out = new PipedOutputStream();
	private String name;
	
	public SFTPOutputStreamable(String name) throws RuntimeException {
		try {
			in.connect(out);
			this.name = name;
		}
		catch (Exception e) {
			throw new RuntimeException(e.getMessage());
		}
	}

	public OutputStream getOutputStream() throws IOException {
		return out;
	}
	
	@Override
	public InputStream getInputStream() {
		return in;
	}

	@Override
	public String getName() {
		return name;
	}

	@Override
	public long getLength() {
		return 1l; //we do not know length. Should only be a problem when logging percentages.
	}

}
