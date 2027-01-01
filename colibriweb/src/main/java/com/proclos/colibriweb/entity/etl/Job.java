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

import com.proclos.colibriweb.ITaskHolder;
import com.proclos.colibriweb.entity.ICopyable;
import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.etl.core.component.ITypes;

import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Transient;

@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "dType", discriminatorType = DiscriminatorType.INTEGER)
@DiscriminatorValue(ComponentTypes.JOB_Value)
public class Job extends Component implements ITaskHolder, ICopyable<Job> {

	/**
	 * 
	 */
	private static final long serialVersionUID = 5887909968651641705L;
	@ManyToOne(fetch = FetchType.LAZY)
	private FetchInterval interval;
	private Boolean isManual = true;
	private Boolean isService = false;
	/**
	 * Set by an import in guarded mode: the project file runs this new job by itself (scheduled or as a service), and it was
	 * made manual here until someone clears it (changes its manual or service flag, or keeps it manual on purpose). Not part
	 * of the project file.
	 */
	private Boolean pendingClearance;
	@Transient
	private Connection connection;

	public Job() {
		setdType(ComponentTypes.JOB);
	}

	@Override
	public FetchInterval getInterval() {
		return interval;
	}

	@Override
	public Boolean getIsManual() {
		return isManual;
	}

	public void setInterval(FetchInterval interval) {
		this.interval = interval;
	}

	@Override
	public void setIsManual(Boolean isManual) {
		this.isManual = isManual;
	}

	@Override
	public Job copyOf() {
		return copyOf(new Job());
	}

	@Override
	public Boolean getIsService() {
		return isService;
	}

	public void setIsService(Boolean isService) {
		this.isService = isService;
	}

	public Boolean getPendingClearance() {
		return pendingClearance;
	}

	public void setPendingClearance(Boolean pendingClearance) {
		this.pendingClearance = pendingClearance;
	}

	/**
	 * The job list's marker of how the job runs here: an import's pending clearance, a service, scheduled; none when it
	 * runs only when started.
	 */
	@UIDisplay(pos = 2, area = "left", width = "25px", searchable = false, display = "Run", visible = true, type = "icon")
	public String getRunIcon() {
		if (isPendingClearance()) {
			return "pending_actions";
		}
		if (Boolean.FALSE.equals(isManual) && Boolean.TRUE.equals(isService)) {
			return "sync";
		}
		if (Boolean.FALSE.equals(isManual) && interval != null) {
			return "schedule";
		}
		return null;
	}

	/** True while an import's clearance is pending ({@link #getPendingClearance()}). */
	public boolean isPendingClearance() {
		return Boolean.TRUE.equals(pendingClearance);
	}

	/** How the job would run by itself, e.g. "as a service, every 5 minutes (0 &#42;/5 * * * ?)"; null if it would not. */
	public String describeOwnRun() {
		String when = interval == null ? null
				: interval.getLabel() != null && !interval.getLabel().isBlank() && !interval.getLabel().equals(interval.getName())
						? interval.getLabel() + " (" + interval.getName() + ")"
						: interval.getName();
		if (Boolean.TRUE.equals(isService)) {
			return when != null ? "as a service, rerun " + when : "as a service";
		}
		return when != null ? "scheduled, " + when : null;
	}

	/** For a job that came with a copy: what runs by itself would run twice, so it is manual until someone clears it, as after an import. */
	public void awaitClearance() {
		if (!Boolean.TRUE.equals(isManual) && describeOwnRun() != null) {
			setIsManual(true);
			setPendingClearance(true);
		}
	}

	/** Takes over how the other job runs here: schedule, service, manual, clearance. */
	public void keepScheduleOf(Job other) {
		setIsManual(other.getIsManual());
		setIsService(other.getIsService());
		setPendingClearance(other.getPendingClearance());
		setInterval(other.getInterval());
	}

	@Override
	public <S extends Job> S copyOf(S copy) {
		copy = super.copyOf(copy);
		copy.keepScheduleOf(this);
		return copy;
	}

	@Override
	public String getTypeLabel() {
		return getTypeLabel(ITypes.Jobs);
	}

	@Override
	public Connection getConnection() {
		return connection;
	}

	@Override
	public void setConnection(Connection connection) {
		this.connection = connection;
	}

	@Override
	public void initializeEntity(int level) {
		super.initializeEntity(level);
		if (getInterval() != null)
			getInterval().initialize(level);
	}

}
