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

package com.proclos.etl.core.config;

import java.util.EventObject;
import org.jdom2.Element;

import com.proclos.etl.core.component.Locator;

/**
 * The event class all registered {@link IChangeListener} gets notified with on a configuration change.
 * 
 * @author Christian Schwarzinger
 *
 */
public class ConfigurationChangeEvent extends EventObject {

    private static final long serialVersionUID = 8261752900848970998L;
    private Element oldValue;
    private Element newValue;
    private Locator locator;

    public ConfigurationChangeEvent(Object source, Locator locator, Element oldValue, Element newValue) {
        super(source);
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.locator = locator;
    }

    /**
     * gets the old value of the changed configuration. NULL if the configuration was newly added.
     * 
     * @return the old configuration value
     */
    public Element getOldValue() {
        return oldValue;
    }

    /**
     * gets the new value of the changed configuration.
     * 
     * @return the new configuration value
     */
    public Element getNewValue() {
        return newValue;
    }

    /**
     * gets the address in project space, where the change of configuration occured.
     * 
     * @return the address in project space
     */
    public Locator getLocator() {
        return locator;
    }
}
