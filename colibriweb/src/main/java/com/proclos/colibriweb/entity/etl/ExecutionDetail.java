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

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.util.Locale;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ITypes.MainManagers;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.IExecutionDetail;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(indexes = { @Index(name = "executiondetail_executioninfo_id_idx", columnList = "executioninfo_id") }) // foreign keys: deletes and lookups without a full scan
public class ExecutionDetail implements IExecutionDetail, ITransferableEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.AUTO)
	private Long id;
	private Integer version;
	@Column(length = 1000)
	private String locator;
	private String type;
	@Enumerated(EnumType.STRING)
	private ITypes.MainManagers scope;
	private Long runtime = 0l;
	private Long processedInputRows = 0l;
	private Long processedOutputRows = 0l;
	private Integer inputCalls = 0;
	private Integer outputCalls = 0;
	@Transient
	private Long resultId; // transient
	@ManyToOne(fetch = FetchType.LAZY)
	private ExecutionInfo executionInfo;

	/** The runtime (stored in microseconds) in milliseconds for the list: 1,512.8 ms, 0.4 ms; with a bar against the execution's longest detail. */
	@UIDisplay(pos = 8, display = "time", styleClass = "gma-align-right", width = "200px", sort = "runtime", type = "bar")
	public String getRuntimeText() {
		return new DecimalFormat("#,##0.0 'ms'", DecimalFormatSymbols.getInstance(Locale.ROOT)).format((runtime == null ? 0 : runtime) / 1000.0);
	}

	public ExecutionInfo getExecutionInfo() {
		return executionInfo;
	}

	@Override
	@UIDisplay(pos = 0, display = "ID", area = "left", styleClass = "gma-align-left", visible = false, style = "")
	public Long getId() {
		return id;
	}

	@Override
	@UIDisplay(pos = 4, display = "#in", width = "60px", searchable = true)
	public Integer getInputCalls() {
		return inputCalls;
	}

	@Override
	@UIDisplay(pos = 2, display = "Component", area = "left", styleClass = "gma-align-left", visible = true, style = "", searchable = true)
	public String getLocator() {
		return locator;
	}

	@Override
	public String getName() {
		return Locator.parse(locator).getName();
	}

	@Override
	@UIDisplay(pos = 5, display = "#out", width = "60px", searchable = true)
	public Integer getOutputCalls() {
		return outputCalls;
	}

	@Override
	@UIDisplay(pos = 6, display = "-rows", width = "80px", searchable = true)
	public Long getProcessedInputRows() {
		return processedInputRows;
	}

	@Override
	@UIDisplay(pos = 7, display = "rows-", width = "80px", searchable = true)
	public Long getProcessedOutputRows() {
		return processedOutputRows;
	}

	@Override
	public Long getResultId() {
		return getExecutionInfo() != null ? getExecutionInfo().getId() : resultId;
	}

	@Override
	public Long getRuntime() {
		return runtime;
	}

	@Override
	@UIDisplay(pos = 1, display = "Scope", width = "100px", searchable = true)
	public MainManagers getScope() {
		return scope;
	}

	@Override
	@UIDisplay(pos = 3, display = "Type", width = "150px", visible = false, searchable = true)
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

	@Override
	public void setInputCalls(Integer inputCalls) {
		this.inputCalls = inputCalls;
	}

	@Override
	public void setLocator(String locator) {
		this.locator = locator;
	}

	@Override
	public void setOutputCalls(Integer outputCalls) {
		this.outputCalls = outputCalls;
	}

	@Override
	public void setProcessedInputRows(Long processedInputRows) {
		this.processedInputRows = processedInputRows;
	}

	@Override
	public void setProcessedOutputRows(Long processedOutputRows) {
		this.processedOutputRows = processedOutputRows;
	}

	@Override
	public void setResultId(Long resultId) {
		this.resultId = resultId;
	}

	@Override
	public void setRuntime(Long runtime) {
		this.runtime = runtime;
	}

	@Override
	public void setScope(MainManagers scope) {
		this.scope = scope;
	}

	@Override
	public void setType(String type) {
		this.type = type;
	}

	public void setVersion(Integer version) {
		this.version = version;
	}

	@Override
	public Boolean getActive() {
		return null;
	}

	@Override
	public Instant getCreationDate() {
		return getExecutionInfo().getCreationDate();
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
	@Transient
	public Element toXml() throws ExportException {
		return null;
	}

	@Override
	public void fromXml(Element element, EntityManager manager) throws ImportException {
	}

	@Override
	public void setModificationDate(Instant modificatioDate) {
	}

	@Override
	public void applyImportContext(TransferableContext context) {
	}

	@Override
	public void setName(String name) {
	}

	@Override
	public String getLabel() {
		return getName();
	}

}
