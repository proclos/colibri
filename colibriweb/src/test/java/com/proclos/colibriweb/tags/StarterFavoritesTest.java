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

package com.proclos.colibriweb.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Extract;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.entity.olap.View;

/** The favourites a new user starts with ({@link StarterFavorites}). */
class StarterFavoritesTest {

    @Test
    void theTagIsOneWordAmongOthersWhateverTheCase() {
        assertTrue(StarterFavorites.isStarter("start"));
        assertTrue(StarterFavorites.isStarter("sample, Start"));
        assertFalse(StarterFavorites.isStarter("Starter, restart"));
        assertFalse(StarterFavorites.isStarter(null));
        assertFalse(StarterFavorites.isStarter(""));
    }

    /** The home page's lists read favourites by the entity's simple name: a different name would hide them. */
    @Test
    void componentFavouritesHaveTheNamesTheListsReadThemBy() {
        assertEquals(Connection.class.getSimpleName(), StarterFavorites.COMPONENT_CLASSES.get(ComponentTypes.CONNECTION));
        assertEquals(Extract.class.getSimpleName(), StarterFavorites.COMPONENT_CLASSES.get(ComponentTypes.EXTRACT));
        assertEquals(Transform.class.getSimpleName(), StarterFavorites.COMPONENT_CLASSES.get(ComponentTypes.TRANSFORM));
        assertEquals(Load.class.getSimpleName(), StarterFavorites.COMPONENT_CLASSES.get(ComponentTypes.LOAD));
        assertEquals(Job.class.getSimpleName(), StarterFavorites.COMPONENT_CLASSES.get(ComponentTypes.JOB));
        assertEquals(View.class.getSimpleName(), StarterFavorites.COMPONENT_CLASSES.get(ComponentTypes.VIEW));
        assertEquals(6, StarterFavorites.COMPONENT_CLASSES.size()); // not the Views inside dashboards
    }
}
