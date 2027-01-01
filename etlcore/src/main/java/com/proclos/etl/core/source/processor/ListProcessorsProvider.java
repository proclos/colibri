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

package com.proclos.etl.core.source.processor;

import java.util.List;
import java.util.Queue;
import java.util.LinkedList;

public class ListProcessorsProvider implements IProcessorsProvider {

	private LinkedList<IProcessor> processors;
	private int currentProcessorNumber = 0;

	public ListProcessorsProvider(List<IProcessor> processors) {
		this.processors = new LinkedList<>(processors);
	}

	@Override
	public int size() {
		return processors.size();
	}

	@Override
	public boolean hasNext() {
		return currentProcessorNumber < size();
	}

	@Override
	public IProcessor next() {
		return processors.get(currentProcessorNumber++);
	}

	@Override
	public Queue<IProcessor> getAvailable() {
		return processors;
	}

}
