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

package com.proclos.etl.core.util;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;

public class MailUtil {

	private static IMailBridge mailBridge;

	private String emailMsgTxt;
	private String emailSubjectTxt;

	/* Add List of Email address to who email needs to be sent to */
	private List<String> emailList = new ArrayList<String>();
	private List<File> attachmentsList = new ArrayList<File>();

	private static final Logger log = LogManager.getLogger(MailUtil.class);

	public void addRecipient(String recepient) {
		emailList.add(recepient);
	}

	public void addAttachment(String filename) throws Exception {
		File file = new File(getFilePath(filename));
		if (!file.exists()) {
			throw new Exception("File " + filename + " does not exist and therefor can be attached.");
		}
		attachmentsList.add(file);
	}

	protected String getDataDir() {
		return Settings.getInstance().getDataDir();
	}

	public String getFilePath(String filename) {
		if (FileUtil.isRelativ(filename)) {
			String dir = getDataDir();
			filename = dir + File.separator + filename;
			filename = filename.replace("/", File.separator);
			filename = filename.replace("\\", File.separator);
		}
		return filename;
	}

	public void setSubject(String subject) {
		emailSubjectTxt = subject;
	}

	public void setMessage(String message) {
		emailMsgTxt = message;
	}

	public void send() throws ComponentRuntimeException {
		try {
			mailBridge.sendMail(emailList, emailSubjectTxt, emailMsgTxt, attachmentsList);
		} catch (Exception e) {
			// e.g. a TimeoutException carries no message: Errors.describe names its type instead of "null"
			throw new ComponentRuntimeException("Unable to send mail: " + Errors.describe(e), e);
		}
		log.info("Successfully sent mail.");
	}

	public static void setMailBridge(IMailBridge bridge) {
		mailBridge = bridge;
	}

}
