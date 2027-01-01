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

package com.proclos.etl.components.extract;

import java.util.List;

import com.proclos.etl.components.config.extract.CalendarExtractConfigurator;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelDescriptor;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Options;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.TreeManagerProcessor;

public class CalendarExtract extends TreeSource implements IExtract {

	private Options options;
	private List<LevelDescriptor> levels;

	public CalendarExtract() {
		setConfigurator(new CalendarExtractConfigurator());
	}

	public CalendarExtractConfigurator getConfigurator() {
		return (CalendarExtractConfigurator) super.getConfigurator();
	}

	private Options getOptions() {
		return options;
	}

	private List<LevelDescriptor> getLevels() {
		return levels;
	}

	private LevelDescriptor getLevel(Levels name) {
		for (LevelDescriptor l : getLevels())
			if (l.getName().equals(name))
				return l;
		return null;
	}

	private boolean existsLevel(Levels name) {
		return getLevel(name) != null;
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		return initTreeProcessor(new TreeManagerProcessor(new CalendarGenerator(getLevels(), getOptions(), (ITreeManager) getTreeManager(), null).buildTree()), Facets.HIDDEN);
	}

	public void init() throws InitializationException {
		try {
			super.init();
			options = getConfigurator().getOptions();
			levels = getConfigurator().getLevels(options);
			if (existsLevel(Levels.weeks) && getOptions().getMonthsOffset() != 0)
				throw new InitializationException("Level Weeks is not possible in combination with a months offset");
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
