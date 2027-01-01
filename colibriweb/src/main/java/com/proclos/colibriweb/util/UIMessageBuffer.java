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

package com.proclos.colibriweb.util;

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.addGlobalWarn;

import java.util.ArrayList;
import java.util.List;


public class UIMessageBuffer {

    private List<String> errorMessages = new ArrayList<>();
    private List<String> warnMessages = new ArrayList<>();

    public List<String> getErrorMessages() {
        return errorMessages;
    }

    public void setErrorMessages(List<String> errorMessages) {
        this.errorMessages = errorMessages;
    }

    public List<String> getWarnMessages() {
        return warnMessages;
    }

    public void setWarnMessages(List<String> warnMessages) {
        this.warnMessages = warnMessages;
    }

    public void flush() {
        errorMessages.forEach(m -> addGlobalError(m));
        warnMessages.forEach(m -> addGlobalWarn(m));
        errorMessages.clear();
        warnMessages.clear();
    }

}
