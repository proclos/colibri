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

import java.util.EventListener;

import com.proclos.etl.core.execution.ExecutionState;

/**
 * Interface to receive notification of the change of configuration
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IChangeListener extends EventListener {

    /**
     * Handler to be called on a change in configuration
     * 
     * @param e the ConfigurationChangeEvent
     */
    public void configurationChanged(ConfigurationChangeEvent e);

    public void executionFinished(ExecutionState state);

    public void executionStopping(ExecutionState state);

    public void executionFinishing(ExecutionState state);
}
