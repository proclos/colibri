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

package com.proclos.colibriweb.system.config;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class FilterProvider {

    public static FilterGroup<?> getActiveFilter() {
        List<FilterDefinition> definitions = new ArrayList<FilterDefinition>();
        FilterDefinition all = new FilterDefinition();
        all.setName("All");
        definitions.add(all);
        FilterDefinition active = new FilterDefinition();
        active.setName("Active");
        active.setCondition("active = true", true);
        active.setDefaultValue("true");
        definitions.add(active);
        FilterDefinition inactive = new FilterDefinition();
        inactive.setName("Inactive");
        inactive.setCondition("active = false", true);
        definitions.add(inactive);
        return new OneMenuFilter<>("Status", definitions);
    }

    public static FilterGroup<?> getSelectedFilter(Supplier<String> selectedValueProvider) {
        List<FilterDefinition> definitions = new ArrayList<FilterDefinition>();
        FilterDefinition all = new FilterDefinition();
        all.setName("All");
        definitions.add(all);
        FilterDefinition selected = new FilterDefinition();
        selected.setName("Selected");
        selected.setCondition("id in  ", true);
        selected.getCondition().setValueProvider(selectedValueProvider);
        selected.setDefaultValue("true");
        definitions.add(selected);
        FilterDefinition notSelected = new FilterDefinition();
        notSelected.setName("Not Selected");
        notSelected.setCondition("id not in  ", true);
        notSelected.getCondition().setValueProvider(selectedValueProvider);
        definitions.add(notSelected);
        return new OneMenuFilter<>("Display", definitions);
    }
}
