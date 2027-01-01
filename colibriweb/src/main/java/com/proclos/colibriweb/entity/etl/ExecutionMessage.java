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

package com.proclos.colibriweb.entity.etl;

import java.time.Instant;

import org.apache.logging.log4j.Level;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.component.Locator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "executionmessage_executioninfo_id_idx", columnList = "executioninfo_id") }) // foreign keys: deletes and lookups without a full scan
public class ExecutionMessage implements ITransferableEntity {

	private Integer version;
	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "executionmessage_seq")
	@SequenceGenerator(name = "executionmessage_seq", sequenceName = "executionmessage_seq", allocationSize = 1)
	private Long id;
	private Long timestamp;
	private String type;
	private Integer intType;
	@Column(columnDefinition = "TEXT")
	private String message;
	@Column(length = 1000)
	private String locator;
	@Column(columnDefinition = "TEXT")
	private String variables;
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "executioninfo_id", referencedColumnName = "id")
	private ExecutionInfo executionInfo;

	public ExecutionMessage() {
	}

	public ExecutionMessage(ExecutionInfo info, String type, Long timestamp, Locator locator, String message, String variables) {
		setExecutionInfo(info);
		setMessage(message);
		setType(type);
		setIntType(Level.toLevel(type).intLevel());
		setTimestamp(timestamp);
		setVariables(variables);
		if (locator != null) {
			setLocator(locator.toString());
		}
	}

	public ExecutionInfo getExecutionInfo() {
		return executionInfo;
	}

	@Override
	@UIDisplay(pos = 0, display = "ID", area = "left", styleClass = "gma-align-left", visible = false, style = "")
	public Long getId() {
		return id;
	}

	public Integer getIntType() {
		return intType;
	}

	public String getMessage() {
		return message;
	}

	@UIDisplay(pos = 3, display = "Message", area = "center", styleClass = "gma-align-left", visible = true, sort = "timestamp", searchable = true, searchField = "message")
	public String getRawMessage() {
		int prefix = message == null ? -1 : message.indexOf(" : ");
		return prefix < 0 ? message : message.substring(prefix + 3);
	}

	public Long getTimestamp() {
		return timestamp;
	}

	@UIDisplay(pos = 1, display = "Level", area = "left", styleClass = "gma-align-left", visible = true, width = "52px", searchable = true)
	public String getType() {
		return type;
	}

	@Version
	public Integer getVersion() {
		return version;
	}

	public void setExecutionInfo(ExecutionInfo executionInfo) {
		this.executionInfo = executionInfo;
	}

	@Override
	public void setId(Long id) {
		this.id = id;
	}

	public void setIntType(Integer intType) {
		this.intType = intType;
	}

	public void setMessage(String message) {
		this.message = message;
	}

	public void setTimestamp(Long timestamp) {
		this.timestamp = timestamp;
	}

	public void setType(String type) {
		this.type = type;
	}

	public void setVersion(Integer version) {
		this.version = version;
	}

	@UIDisplay(pos = 20, display = "Locator", styleClass = "gma-align-left", area = "right", visible = false, style = "", searchable = true)
	public String getLocator() {
		return locator;
	}

	public void setLocator(String locator) {
		this.locator = locator;
	}

	@Override
	public Boolean getActive() {
		return true;
	}

	@Override
	public Instant getCreationDate() {
		return Instant.ofEpochMilli(getTimestamp());
	}

	@Override
	public ColibriUser getCreator() {
		return getExecutionInfo().getCreator();
	}

	@Override
	public Instant getModificationDate() {
		return getCreationDate();
	}

	@Override
	public ColibriUser getModificator() {
		return getCreator();
	}

	@Override
	public void initialize(int level) {
	}

	@Override
	public void setActive(Boolean active) {
	}

	@Override
	public Element toXml() throws ExportException {
		return null;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {

	}

	@Override
	@UIDisplay(pos = 10, display = "Component", styleClass = "gma-align-left", area = "right", visible = true, style = "", sort = "executionInfo.name")
	public String getName() {
		return getExecutionInfo().getName();
	}

	@Transient
	@UIDisplay(pos = 2, format = "yyyy-MM-dd HH:mm:ss", display = "Time", styleClass = "gma-align-right", area = "left", visible = true, width = "125px", sort = "timestamp")
	public Instant getDate() {
		return Instant.ofEpochMilli(getTimestamp());
	}

	@Override
	public void setModificationDate(Instant modificatioDate) {
	}

	@Override
	public void applyImportContext(TransferableContext context) {
	}

	@UIDisplay(pos = 21, display = "Variables", styleClass = "gma-align-left", area = "right", visible = false, style = "")
	public String getVariables() {
		return variables;
	}

	public void setVariables(String variables) {
		this.variables = variables;
	}

	@Override
	public void setName(String name) {
	}

	@Override
	public String getLabel() {
		return getName();
	}

}
