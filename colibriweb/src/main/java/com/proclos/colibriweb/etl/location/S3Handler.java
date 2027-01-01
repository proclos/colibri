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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.file.FileDescriptor;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

public class S3Handler implements IFileLocation, ILocationCallback<S3FileDescriptor> {

	private List<S3FileDescriptor> filesOut = new ArrayList<>();
	private List<File> filesIn = new ArrayList<>();
	private static final Logger log = LogManager.getLogger(S3Handler.class);
	private String region = "eu_central_1";

	public S3Handler(String region) {
		if (region != null) {
			this.region = region;
		}
	}

	private S3FileDescriptor resolveFilename(String filename) throws ComponentRuntimeException {
		String[] locInfo = filename.split("@");
		if (locInfo.length < 2) {
			throw new ComponentRuntimeException("Filename must be in format: file@bucket");
		}
		S3FileDescriptor l = new S3FileDescriptor();
		l.bucketName = locInfo[1];
		l.keyName = locInfo[0];
		if (locInfo.length > 2) {
			l.hostName = locInfo[2];
		}
		return l;
	}

	@Override
	public String convertFilename(SSLModes sslMode, String filename) {
		try {
			S3FileDescriptor t = resolveFilename(filename);
			return t.keyName + "@" + t.bucketName + (t.hostName != null ? "@" + t.hostName : "");
		} catch (ComponentRuntimeException e) {
			return filename;
		}
	}

	@Override
	public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		try (InputStream _ = getInputStream(filename, sslMode, user, password)) {
		} catch (ComponentRuntimeException e) {
			if (warnIfNotExist) {
				log.warn(filename + " does not exist on location " + getName());
			} else {
				throw e;
			}
		} catch (IOException e1) {
			throw new ComponentRuntimeException(e1);
		}
	}

	private S3Client getClient(String user, String password, String host) {
		AwsBasicCredentials awsCreds = AwsBasicCredentials.create(user, password);
		S3ClientBuilder builder = S3Client.builder()
				.credentialsProvider(StaticCredentialsProvider.create(awsCreds))
				.region(Region.of(region.toLowerCase().replace('_', '-')));
		if (host != null) { // custom S3 endpoint
			builder.endpointOverride(URI.create(host)).forcePathStyle(true);
		}
		return builder.build();
	}

	@Override
	public boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		S3FileDescriptor t = resolveFilename(filename);
		try (S3Client s3Client = getClient(user, password, t.hostName)) {
			s3Client.headObject(HeadObjectRequest.builder().bucket(t.bucketName).key(t.keyName).build());
			return true;
		} catch (NoSuchKeyException e) {
			return false;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Error for file " + filename + ": " + e.getMessage(), e);
		}
	}

	@Override
	public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		File f = null;
		try {
			S3FileDescriptor t = resolveFilename(filename);
			f = FileUtil.getTempFile(new File(t.keyName).getName());
			try (S3Client s3Client = getClient(user, password, t.hostName)) {
				try (ResponseInputStream<GetObjectResponse> s3Stream = s3Client
						.getObject(GetObjectRequest.builder().bucket(t.bucketName).key(t.keyName).build());
						FileOutputStream outputStream = new FileOutputStream(f)) {
					s3Stream.transferTo(outputStream);
				}
			}
			S3FileDescriptor d = new S3FileDescriptor();
			filesIn.add(f);
			d.setFile(f);
			return new LocationInputStream<S3FileDescriptor>(new FileInputStream(f), this, d);
		} catch (Exception e) {
			if (f != null) {
				filesIn.remove(f);
				f.delete();
			}
			throw new ComponentRuntimeException("Error for file " + filename + ": " + e.getMessage());
		}
	}

	public URL getPresignedURL(String filename, String user, String password, Date expiry) throws ComponentRuntimeException {
		try {
			S3FileDescriptor t = resolveFilename(filename);
			Instant expiryInstant = (expiry != null) ? expiry.toInstant() : Instant.now().plus(Duration.ofDays(7));
			S3Presigner.Builder presignerBuilder = S3Presigner.builder()
					.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(user, password)))
					.region(Region.of(region.toLowerCase().replace('_', '-')));
			if (t.hostName != null) {
				presignerBuilder.endpointOverride(URI.create(t.hostName)).serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build()); // as getClient
			}
			try (S3Presigner presigner = presignerBuilder.build()) {
				Duration signDuration = Duration.between(Instant.now(), expiryInstant);
				PresignedGetObjectRequest presignedRequest = presigner.presignGetObject(
						GetObjectPresignRequest.builder()
								.signatureDuration(signDuration)
								.getObjectRequest(r -> r.bucket(t.bucketName).key(t.keyName))
								.build());
				return presignedRequest.url();
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Error getting presignedURL " + filename + ": " + e.getMessage());
		}
	}

	@Override
	public long getResponseLastModified(String urlstring, SSLModes sslMode, String user, String password) {
		return 0;
	}

	private void save(S3FileDescriptor d) throws IOException {
		try {
			try (S3Client s3Client = getClient(d.getUsername(), d.getPassword(), d.getHostname())) {
				s3Client.putObject(
						PutObjectRequest.builder().bucket(d.getBucketName()).key(d.getKeyName()).build(),
						RequestBody.fromFile(d.getFile()));
			}
		} catch (Exception e) {
			throw new IOException("Error for file " + d.getKeyName() + " in bucket " + d.getBucketName() + ": " + e.getMessage());
		}
	}

	@Override
	public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		S3FileDescriptor d = resolveFilename(filename);
		d.setUsername(user);
		d.setPassword(password);
		File file = new File(filename);
		File tempFile = FileUtil.getTempFile(file.getName());
		d.setFile(tempFile);
		filesOut.add(d);
		try {
			return new LocationOutputStream<S3FileDescriptor>(new FileOutputStream(tempFile), this, d);
		} catch (FileNotFoundException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	public void close() throws ComponentRuntimeException {
		// handle leftovers when stream not closed, should never happen.
		for (S3FileDescriptor d : filesOut) {
			log.warn("S3 Handler: Unsaved leftover " + d.getKeyName() + " on output detected. Doing cleanup...");
			d.getFile().delete();
		}
		filesOut.clear();
		for (File f : filesIn) {
			log.warn("S3 Handler: Leftover " + f.getName() + " on input detected. Doing cleanup...");
			f.delete();
		}
		filesIn.clear();
	}

	@Override
	public boolean isWriteable() {
		return true;
	}

	@Override
	public String getName() {
		return FileLocation.S3.toString();
	}

	@Override
	public void writeDone(S3FileDescriptor info) throws IOException {
		if (filesOut.contains(info)) { // ensure to process only once
			try {
				save(info);
			} finally {
				filesOut.remove(info);
				info.getFile().delete();
			}
		}
	}

	@Override
	public void readDone(S3FileDescriptor info) throws IOException {
		if (filesIn.contains(info.getFile())) { // ensure to process only once
			try {
				info.getFile().delete();
			} finally {
				filesIn.remove(info.getFile());
			}
		}
	}

	public List<FileDescriptor> getFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user, String password)
			throws ComponentRuntimeException {
		List<FileDescriptor> result = new ArrayList<>();
		S3FileDescriptor t = resolveFilename(dirname);
		ListObjectsV2Request.Builder reqBuilder = ListObjectsV2Request.builder()
				.bucket(t.bucketName).maxKeys(10000).prefix(t.keyName);
		if (!recursive) {
			reqBuilder.delimiter("/");
		}
		try (S3Client s3Client = getClient(user, password, t.hostName)) {
			ListObjectsV2Request req = reqBuilder.build();
			ListObjectsV2Response response;
			do {
				response = s3Client.listObjectsV2(req);
				for (S3Object s : response.contents()) {
					FileDescriptor d = FileDescriptor.ofFile(s.key(),
							s.key() + "@" + t.bucketName + (t.hostName != null ? "@" + t.hostName : ""), s.lastModified(), s.size());
					result.add(d);
				}
				if (!excludeDir) {
					for (software.amazon.awssdk.services.s3.model.CommonPrefix cp : response.commonPrefixes()) {
						FileDescriptor d = FileDescriptor.ofFolder(cp.prefix(),
								cp.prefix() + "@" + t.bucketName + (t.hostName != null ? "@" + t.hostName : ""));
						result.add(d);
					}
				}
				req = reqBuilder.continuationToken(response.nextContinuationToken()).build();
			} while (response.isTruncated());
		}
		if (regexp != null) { // filter on client side since S3 does not support regex
			Pattern pattern = Pattern.compile(regexp);
			return result.stream().filter(d -> pattern.asPredicate().test(d.getName())).collect(Collectors.toList());
		}
		return result;
	}

}
