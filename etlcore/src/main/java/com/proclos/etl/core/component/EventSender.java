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

package com.proclos.etl.core.component;

import javax.swing.event.EventListenerList;

import org.jdom2.Element;

import com.proclos.etl.core.config.ConfigurationChangeEvent;
import com.proclos.etl.core.config.IChangeListener;
import com.proclos.etl.core.execution.ExecutionState;

/**
 * Abstract base class, which supports a notification mechanism, where all registered listener objects get notified on a change in configuration and may react properly. Listeners
 * have to implement the {@link com.proclos.etl.core.config.IChangeListener} interface.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class EventSender implements IEventSender {

    private EventListenerList listenerList;

    public void addChangeListener(IChangeListener listener) {
        if (listenerList == null) {
            listenerList = new EventListenerList();
        }
        // ensure that listeners are present only once
        listenerList.remove(IChangeListener.class, listener);
        listenerList.add(IChangeListener.class, listener);
    }

    public void addChangeListeners(IChangeListener[] listeners) {
        for (int i = 0; i < listeners.length; i++) {
            addChangeListener(listeners[i]);
        }
    }

    public void removeChangeListener(IChangeListener l) {
        if (listenerList != null) {
            listenerList.remove(IChangeListener.class, l);
        }
    }

    public IChangeListener[] getChangeListeners() {
        return listenerList != null ? listenerList.getListeners(IChangeListener.class) : new IChangeListener[0];
    }

    /**
     * notify all registered listeners, that a config change has occurred.
     * 
     * @param locator  the locator of the {@link ILocatable}, which has a changed config.
     * @param oldValue the old config
     * @param newValue the new config
     */
    protected void fireConfigChanged(Locator locator, Element oldValue, Element newValue) {
        if (listenerList != null) {
            ConfigurationChangeEvent configurationChangeEvent = new ConfigurationChangeEvent(this, locator, oldValue, newValue);
            Object[] listeners = listenerList.getListeners(IChangeListener.class);
            for (int i = 0; i < listeners.length; i++) {
                ((IChangeListener) listeners[i]).configurationChanged(configurationChangeEvent);
            }
        }
    }

    protected void fireExecutionFinishing(ExecutionState state) {
        if (listenerList != null) {
            Object[] listeners = listenerList.getListeners(IChangeListener.class);
            for (int i = 0; i < listeners.length; i++) {
                ((IChangeListener) listeners[i]).executionFinishing(state);
            }
        }
    }

    protected void fireExecutionFinished(ExecutionState state) {
        if (listenerList != null) {
            Object[] listeners = listenerList.getListeners(IChangeListener.class);
            for (int i = 0; i < listeners.length; i++) {
                ((IChangeListener) listeners[i]).executionFinished(state);
            }
        }
    }

    protected void fireExecutionStopping(ExecutionState state) {
        if (listenerList != null) {
            Object[] listeners = listenerList.getListeners(IChangeListener.class);
            for (int i = 0; i < listeners.length; i++) {
                ((IChangeListener) listeners[i]).executionStopping(state);
            }
        }
    }

}
