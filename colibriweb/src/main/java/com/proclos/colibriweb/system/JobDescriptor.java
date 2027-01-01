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

package com.proclos.colibriweb.system;

import java.util.Date;

import com.proclos.colibriweb.entity.user.ColibriUser;

public class JobDescriptor {

    public static final String JOB = "job";
    public static final String SERVICE = "service";

    private String jobName;
    private String description;
    private String type = JOB;
    private Long componentId;
    private Long executionId;
    private boolean persistent;
    private ColibriUser user;
    private long runtime;
    private Date lastStart;
    private Date lastEnd;
    private boolean mailOnError = false;

    public String getDescription() {
        return description;
    }

    public String getJobName() {
        return jobName;
    }

    public long getRuntime() {
        return runtime;
    }

    public String getType() {
        return type;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public void setJobName(String jobName) {
        this.jobName = jobName;
    }

    public void setRuntime(long runtime) {
        this.runtime = runtime;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Long getComponentId() {
        return componentId;
    }

    public void setComponentId(Long componentId) {
        this.componentId = componentId;
    }

    public Long getExecutionId() {
        return executionId;
    }

    public void setExecutionId(Long executionId) {
        this.executionId = executionId;
    }

    public boolean isPersistent() {
        return persistent;
    }

    public void setPersistent(boolean persistent) {
        this.persistent = persistent;
    }

    public ColibriUser getUser() {
        return user;
    }

    public void setUser(ColibriUser user) {
        this.user = user;
    }

    public Date getLastStart() {
        return lastStart;
    }

    public void setLastStart(Date lastStart) {
        this.lastStart = lastStart;
    }

    public Date getLastEnd() {
        return lastEnd;
    }

    public void setLastEnd(Date lastEnd) {
        this.lastEnd = lastEnd;
    }

    public boolean isMailOnError() {
        return mailOnError || SERVICE.equals(type);
    }

    public void setMailOnError(boolean mailOnError) {
        this.mailOnError = mailOnError;
    }

}
