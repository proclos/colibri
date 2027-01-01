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

import com.proclos.etl.core.file.FileDescriptor.Trait;
import java.util.Set;
import java.util.Map;
import java.util.EnumSet;
import java.time.Instant;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

import org.apache.commons.io.input.ProxyInputStream;
import org.apache.commons.io.output.ProxyOutputStream;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.file.FileDescriptor;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.util.Tuple;

import io.opentelemetry.context.Context;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.sftp.FileAttributes;
import net.schmizz.sshj.sftp.FileMode.Type;
import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.SFTPClient;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;
import net.schmizz.sshj.xfer.FilePermission;

public class SFTPHandler implements IFileLocation {

	private List<Future<?>> futures = new ArrayList<>();

	// TODO Verification works on ssh known hosts. Clarify how to use
	private class NoHostKeyVerifier implements HostKeyVerifier {

		@Override
		public boolean verify(String hostname, int port, PublicKey key) {
			return true;
		}

		@Override
		public List<String> findExistingAlgorithms(String hostname, int port) {
			return new ArrayList<String>();
		}

	}

	private SSHClient ssh;

	private URI getFileURI(String filename) throws ComponentRuntimeException {
		try {
			URI uri = new URI(filename);
			return uri;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	private SFTPClient getClient(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		if (ssh == null) {
			try {
				URI uri = getFileURI(filename);
				ssh = new SSHClient();
				int timeout = Settings.getInstance().getConnectTimeout() * 1000;
				ssh.setConnectTimeout(timeout);
				ssh.setTimeout(timeout); // a server that accepts and then stays silent
				if (SSLModes.trust.equals(sslMode)) {
					ssh.addHostKeyVerifier(new NoHostKeyVerifier());
				} else {
					ssh.loadKnownHosts();
				}
				ssh.connect(uri.getHost(), uri.getPort() > 0 ? uri.getPort() : 22);
				ssh.authPassword(user, password);
				ssh.getSocket().setSoTimeout(0); // from here on each request has its own limit (sshj), and a slow source may pause
			} catch (Exception e) {
				disconnect(); // not left half open for the next call
				throw new ComponentRuntimeException(e.getMessage());
			}
		}
		try {
			return ssh.newSFTPClient();
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		}
	}

	private void disconnect() {
		if (ssh != null) {
			try {
				ssh.close();
			} catch (IOException e) {
				// nothing more to do
			}
			ssh = null;
		}
	}

	@Override
	public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		try {
			FileDescriptor d = getFileDescriptor(filename, sslMode, user, password);
			if (d == null) {
				throw new ComponentRuntimeException("File \"" + filename + "\" does not exist");
			}
			if (d.is(Trait.FOLDER)) {
				throw new ComponentRuntimeException("\"" + filename + "\" is a directory path. Please provide a file instead.");
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		}
	}

	@Override
	public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		if (getFileDescriptor(filename, sslMode, user, password) == null) { // a failed connection or login is reported as such
			throw new ComponentRuntimeException("File \"" + filename + "\" does not exist!");
		}
		ExecutorService executor = Executor.getIoPool();
		try {
			SFTPInputStreamable streamable = new SFTPInputStreamable();
			Future<?> f = executor.submit(Context.current().wrap(() -> {
				// the pipe is closed on a failure too, or the reader would wait for good
				try (OutputStream pipe = streamable.getOutputStream(); SFTPClient sftp = getClient(filename, sslMode, user, password)) {
					URI uri = getFileURI(filename);
					sftp.get(uri.getPath(), streamable);
					pipe.flush();
				} catch (Exception e) {
					throw new RuntimeException(e.getMessage());
				}
			}));
			return downloadStream(streamable.getInputStream(), f);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		} finally {
			executor.shutdown();
		}
	}

	@Override
	public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		ExecutorService executor = Executor.getIoPool();
		try {
			URI uri = getFileURI(filename);
			mkdirs(splitFilePath(uri.getPath()).getSecond(), filename, sslMode, user, password);
			SFTPOutputStreamable streamable = new SFTPOutputStreamable(uri.getPath());
			Future<?> f = executor.submit(Context.current().wrap(() -> {
				// the pipe is closed on a failure too, or the writer would wait for good once it is full
				try (InputStream pipe = streamable.getInputStream(); SFTPClient sftp = getClient(filename, sslMode, user, password)) {
					sftp.put(streamable, uri.getPath());
				} catch (Exception e) {
					throw new RuntimeException(e.getMessage());
				}
			}));
			futures.add(f);
			return uploadStream(streamable.getOutputStream(), f);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		} finally {
			executor.shutdown();
		}
	}

	/**
	 * The stream the caller writes the file to. Closing it ends the upload's input, waits for the upload and fails if it
	 * failed: the upload runs in a thread of its own, and nobody else would hear of its error.
	 */
	static OutputStream uploadStream(OutputStream pipe, Future<?> upload) {
		return new ProxyOutputStream(pipe) {
			@Override
			public void close() throws IOException {
				IOException closing = null;
				try {
					super.close();
				} catch (IOException e) {
					closing = e; // the upload's own error says more
				}
				try {
					upload.get();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IOException("Upload interrupted", e);
				} catch (ExecutionException e) {
					throw new IOException("Upload failed: " + Errors.describe(e.getCause()), e.getCause());
				}
				if (closing != null) {
					throw closing;
				}
			}
		};
	}

	/** The stream the caller reads the file from. Its end is only an end when the download went through; else it fails. */
	static InputStream downloadStream(InputStream pipe, Future<?> download) {
		return new ProxyInputStream(pipe) {
			@Override
			protected void afterRead(int n) throws IOException {
				if (n >= 0) {
					return;
				}
				try {
					download.get();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IOException("Download interrupted", e);
				} catch (ExecutionException e) {
					throw new IOException("Download failed: " + Errors.describe(e.getCause()), e.getCause());
				}
			}
		};
	}

	@Override
	public boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		return getFileDescriptor(filename, sslMode, user, password) != null; // a failed connection or login is reported as such
	}

	private Tuple<String, String> splitFilePath(String file) {
		return new Tuple<String, String>(file.substring(file.lastIndexOf('/') + 1), file.substring(0, file.lastIndexOf('/')));
	}

	private boolean isDirectory(Type type) {
		return Type.DIRECTORY.equals(type);
	}

	/** The permissions are those of the owner. */
	private FileDescriptor describe(String name, String path, FileAttributes attributes) {
		Set<Trait> traits = EnumSet.noneOf(Trait.class);
		if (isDirectory(attributes.getType())) {
			traits.add(Trait.FOLDER);
		}
		Map.of(FilePermission.USR_R, Trait.READABLE, FilePermission.USR_W, Trait.WRITABLE, FilePermission.USR_X, Trait.EXECUTABLE)
				.forEach((permission, trait) -> {
					if (attributes.getPermissions().contains(permission)) {
						traits.add(trait);
					}
				});
		return new FileDescriptor(name, path, Instant.ofEpochSecond(attributes.getMtime()), attributes.getSize(), traits);
	}

	public FileDescriptor getFileDescriptor(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		try (SFTPClient sftp = getClient(filename, sslMode, user, password)) {
			URI uri = getFileURI(filename);
			FileAttributes attributes = sftp.statExistence(uri.getPath());
			if (attributes != null) {
				Tuple<String, String> splitPath = splitFilePath(uri.getPath());
				return describe(splitPath.getFirst(), splitPath.getSecond(), attributes);
			}
			return null;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		}
	}

	private boolean mkdirs(String path, String filename, SSLModes ssl, String user, String password) throws ComponentRuntimeException {
		try (SFTPClient sftp = getClient(filename, ssl, user, password)) {
			if (sftp.statExistence(path) != null) {
				return false;
			} else {
				sftp.mkdirs(path);
				return true;
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		}
	}

	@Override
	public String convertFilename(SSLModes sslMode, String filename) {
		return filename;
	}

	@Override
	public long getResponseLastModified(String filename, SSLModes sslMode, String user, String password) {
		try {
			return getFileDescriptor(filename, sslMode, user, password).getModificationDate().toEpochMilli();
		} catch (Exception e) {
			return 0l;
		}
	}

	@Override
	public boolean isWriteable() {
		return true;
	}

	@Override
	public void close() throws ComponentRuntimeException {
		if (ssh != null) {
			for (Future<?> f : futures) {
				try {
					f.get();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException e) {
					// reported to the writer when it closed its stream (uploadStream)
				}
			}
			futures.clear();
			disconnect();
		}
	}

	@Override
	public String getName() {
		return FileLocation.SFTP.toString();
	}

	private List<FileDescriptor> listDir(SFTPClient sftp, String dir, String prefix, boolean excludeDir, String regexp, boolean recursive) throws Exception {
		List<FileDescriptor> result = new ArrayList<>();
		Pattern pattern = regexp != null ? Pattern.compile(regexp) : null;
		for (RemoteResourceInfo i : sftp.ls(dir)) {
			FileAttributes attributes = i.getAttributes();
			if (attributes != null) {
				boolean isDirectory = isDirectory(attributes.getType());
				// the expression chooses what is listed, not which folders are searched
				if ((!isDirectory || !excludeDir) && (pattern == null || pattern.matcher(i.getPath()).find())) {
					result.add(describe(i.getName(), prefix + "/" + i.getName(), attributes));
				}
				if (isDirectory && recursive) {
					result.addAll(listDir(sftp, dir + "/" + i.getName(), prefix + "/" + i.getName(), excludeDir, regexp, recursive));
				}
			}
		}
		return result;
	}

	@Override
	public List<FileDescriptor> getFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user, String password)
			throws ComponentRuntimeException {
		List<FileDescriptor> result = new ArrayList<>();
		try (SFTPClient sftp = getClient(dirname, sslMode, user, password)) {
			URI uri = getFileURI(dirname);
			result.addAll(listDir(sftp, uri.getPath(), dirname, excludeDir, regexp, recursive));
		} catch (Exception e) {
			throw new ComponentRuntimeException(e.getMessage());
		}
		return result;
	}

}
