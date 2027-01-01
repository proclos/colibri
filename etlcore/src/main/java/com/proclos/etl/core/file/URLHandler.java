/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.file;

import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.http.NameValuePair;
import org.apache.http.client.utils.DateUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * Handling access to files available on HTTP/HTTPS URLs for different file based connections
 * 
 * @author Andreas Fröhlich
 *
 */
public class URLHandler implements IFileLocation {

	private static final Logger log = LogManager.getLogger(URLHandler.class);

	/** One cookie store per login, so that no connection sends the session of another one. Keys: a hash of the login. */
	private static final Map<String, CookieManager> COOKIES = new ConcurrentHashMap<>();

	public String convertFilename(SSLModes sslMode, String filename) {
		return filename;
	}

	public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {

		if (FileUtil.isURL(filename)) {
			URLConnection urlc = null;
			try {
				urlc = getUrlObject(filename, sslMode, user, password);
				urlc.getInputStream().close();
			} catch (Exception e) {
				throw new ComponentRuntimeException("Could not connect to URL " + withoutLogin(filename) + ": " + Errors.describe(e), e);
			} finally {
				try {
					if (urlc != null && urlc.getInputStream() != null)
						urlc.getInputStream().close();
				} catch (Exception e) {
					// closing is best effort
				}
			}
		} else {
			log.warn("The file " + filename + " is not a valid URL."); // set this to Warning in 6.0
		}
	}

	public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		if (FileUtil.isURL(filename)) {
			URLConnection urlc = null;
			try {
				urlc = getUrlObject(filename, sslMode, user, password);
				return urlc.getInputStream();
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to read file from URL " + withoutLogin(filename) + ": " + Errors.describe(e), e);
			} finally {
			}
		} else {
			throw new ComponentRuntimeException("The file " + filename + " is not a valid URL.");
		}
	}

	public long getResponseLastModified(String urlstring, SSLModes sslMode, String user, String password) {
		URLConnection urlc = null;
		try {
			urlc = getUrlObject(urlstring, sslMode, user, password);
			java.util.Date d = DateUtils.parseDate(urlc.getHeaderField("Last-Modified"));
			return d.getTime();
		} catch (Exception e) {
			log.debug("Error trying to get the Last-Modified property from the response header: " + e.getMessage());
			return 0L;
		} finally {
			try {
				if (urlc != null && urlc.getInputStream() != null)
					urlc.getInputStream().close();
			} catch (Exception e) {
				// closing is best effort
			}
		}
	}

	/** The address for messages, without a login written into it ({@code https://user:password@host/}). */
	static String withoutLogin(String url) {
		return url == null ? null : url.replaceFirst("^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/?#]*@", "$1");
	}

	/**
	 * Opens with the cookie store of this login (the Jedox file manager needs cookies). A connection takes the JVM's default
	 * handler when it is created and keeps it, so the default is this store for that moment only.
	 */
	private static URLConnection open(URL url, String user, String password) throws IOException {
		CookieManager cookies = COOKIES.computeIfAbsent(DigestUtils.sha256Hex(url.getUserInfo() + "\n" + user + "\n" + password),
				k -> new CookieManager(null, CookiePolicy.ACCEPT_ALL));
		synchronized (COOKIES) {
			CookieHandler before = CookieHandler.getDefault();
			CookieHandler.setDefault(cookies);
			try {
				return url.openConnection();
			} finally {
				CookieHandler.setDefault(before);
			}
		}
	}

	protected URLConnection getUrlObject(String urlstring, SSLModes sslMode, String user, String password) throws IOException, ComponentRuntimeException {
		URL url;
		try {
			url = new URI(urlstring).toURL();
		} catch (URISyntaxException e) {
			throw new MalformedURLException(e.getMessage());
		}

		URLConnection urlc = SSLUtil.apply(open(url, user, password), sslMode);
		urlc.setConnectTimeout(Settings.getInstance().getConnectTimeout() * 1000);
		urlc.setReadTimeout(Settings.getInstance().getReadTimeout() * 1000);

		urlc.setRequestProperty("User-Agent", "Mozilla/5.0 ( compatible ) ");
		urlc.setRequestProperty("Accept", "*/*");

		if (url.getUserInfo() != null) {
			String userinfo = URLDecoder.decode(url.getUserInfo(), "UTF-8");
			log.debug("Using URL basic authentication to authenticate from URL userinfo.");
			byte[] authEncBytes = Base64.encodeBase64(userinfo.getBytes());
			urlc.setRequestProperty("Authorization", "Basic " + new String(authEncBytes));
		}
		if (user != null && !user.isEmpty() && password != null && !password.isEmpty()) {
			if (url.getUserInfo() != null) {
				log.warn("Authorisation parameters in URL " + withoutLogin(urlstring) + " are ignored as user and password are set explicitly.");
			}
			String authString = user + ":" + password;
			log.debug("Using URL basic authentication to authenticate.");
			byte[] authEncBytes = Base64.encodeBase64(authString.getBytes());
			urlc.setRequestProperty("Authorization", "Basic " + new String(authEncBytes));
		}

		log.debug("URL Connection created.");
		return urlc;
	}

	protected String getFilenameFromUrl(URLConnection urlc) {
		try {
			String headerField = urlc.getHeaderFields().get("Content-Disposition").get(0);
			return (headerField.split(";")[1]).split("=")[1].trim().replace("\"", "");
		} catch (Exception e) {
			// do nothing, not URL may have this
			return "";
		}
	}

	public static List<NameValuePair> getParameters(String urlStr, String charset) throws ConfigurationException {
		try {
			return org.apache.http.client.utils.URLEncodedUtils.parse(new URI(urlStr), StandardCharsets.UTF_8);
		} catch (URISyntaxException e) {
			throw new ConfigurationException(Errors.describe(e), e);
		}
	}

	@Override
	public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Saving files to URL not supported.");
	}

	@Override
	public void close() throws ComponentRuntimeException {
	}

	@Override
	public boolean isWriteable() {
		return false;
	}

	@Override
	public String getName() {
		return FileLocation.URL.toString();
	}

	public List<FileDescriptor> getFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user, String password)
			throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented for handler " + getName());
	}

}
