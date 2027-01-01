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

package com.proclos.colibriweb.entity.admin;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import com.proclos.colibriweb.entity.SelectionItem;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.etl.core.util.EncryptionUtil;

import jakarta.persistence.Entity;

@Entity
public class GlobalVariable extends SelectionItem {

	private static final Logger log = LogManager.getLogger(GlobalVariable.class);

	/**
	 * 
	 */
	private static final long serialVersionUID = 7712783544952859194L;

	private String value;
	private Boolean encrypted = false;

	@UIDisplay(pos = 1, area = "left", link = true, width = "200px", visible = true, searchable = true)
	@Override
	public String getName() {
		return super.getName();
	}

	@UIDisplay(pos = 2, area = "left", width = "200px", visible = true, searchable = true)
	@Override
	public String getLabel() {
		return super.getLabel();
	}

	@UIDisplay(pos = 99, area = "right", visible = true, searchable = true)
	@Override
	public String getDescription() {
		return super.getDescription();
	}

	@UIDisplay(pos = 3, area = "center", visible = true, searchable = true)
	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
	}

	public Boolean getEncrypted() {
		return encrypted;
	}

	public void setEncrypted(Boolean encrypted) {
		this.encrypted = encrypted;
	}

	public String encrypt(String value) {
		return value != null ? EncryptionUtil.encrypt(value) : null; // a failure is thrown: the plain value must not be stored as encrypted
	}

	public String decrypt(String value) {
		if (value != null) {
			try {
				value = EncryptionUtil.decrypt(value.toString());
			} catch (Exception e) {
				log.error("Global variable not decrypted: " + Errors.describe(e), e);
			}
		}
		return value;
	}

	/** Off: the stored value is removed, not shown; a new one is to be entered. */
	public void toggleEncryption(Boolean encrypted) {
		value = Boolean.FALSE.equals(encrypted) ? null : encrypt(value);
		this.encrypted = encrypted;
	}

	public String getPlainTextValue() {
		return Boolean.TRUE.equals(getEncrypted()) ? decrypt(value) : value;
	}

	public void checkEncrypt() {
		if (Boolean.TRUE.equals(getEncrypted())) {
			value = encrypt(value);
		}
	}

	public String getComment() {
		return getDescription();
	}

	public void setComment(String comment) {
		setDescription(comment);
	}

	public String getDisplayName() {
		return super.getName();
	}

	protected void initializeEntity(int level) {
	}

}
