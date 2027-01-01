/*
 * Copyright (C) 2008-2014 Jedox AG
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

package com.proclos.colibriweb.service;

import jakarta.activation.DataHandler;
import jakarta.xml.bind.annotation.XmlMimeType;

/**
 * SOAP Transport class for simple Server API calls.
 * Read the result, if call was successful.
 * Read the error message, if call was not successful.
 * 
 * @author chris
 *
 */
public class StreamResultDescriptor {

	private boolean valid = true;
	private String errorMessage;
	private String filename;
	private DataHandler result;

	public StreamResultDescriptor() {
	}

	/**
	 * determines, if the result is valid. The result is valid, if no error occurred, while it was calculated.
	 * 
	 * @return true if valid, false otherwise
	 */
	public boolean getValid() {
		return valid;
	}

	/**
	 * sets the validity of the result
	 * 
	 * @param valid
	 */
	public void setValid(boolean valid) {
		this.valid = valid;
	}

	/**
	 * gets the error message of this result. The message describes the reason why the result is not valid.
	 * 
	 * @return the error message
	 */
	public String getErrorMessage() {
		return errorMessage;
	}

	/**
	 * sets an error message describing why the result is not valid. Setting an error message invalidates this result.
	 * 
	 * @param errorMessage
	 */
	public void setErrorMessage(String errorMessage) {
		setValid(false);
		this.errorMessage = errorMessage;
	}

	/**
	 * gets the result data. What it contain is generic and depends on the API-Method where it is used.
	 * 
	 * @return the result data.
	 */
	@XmlMimeType("application/octet-stream")
	public DataHandler getResult() {
		return result;
	}

	/**
	 * sets the result data.
	 * 
	 * @param result
	 */
	public void setResult(DataHandler result) {
		this.result = result;
	}

	public String getFilename() {
		return filename;
	}

	public void setFilename(String filename) {
		this.filename = filename;
	}

}
