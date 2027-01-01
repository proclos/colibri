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

package com.proclos.colibriweb.modules;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.UIDisplay;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.system.AnnotationLoader;
import com.proclos.colibriweb.system.ColibriAnnotationInfo;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Named;
import jakarta.servlet.ServletContext;

/**
 * Manager class for handling restrictions
 * 
 * @author Bernhard Hablesreiter
 * 
 */
@Named("uiDisplayManager")
@ApplicationScoped
public class UIDisplayManager {
	/**
	 * 
	 */

	private Map<Class<?>, Map<String, ColibriAnnotationInfo<UIDisplay>>> searchFieldMap;

	private static final Logger logger = LogManager.getLogger(UIDisplayManager.class);

	@Inject
	ScopeProvider scopeProvider;

	public void create(@Observes StartupEvent ev, ServletContext context) {
		logger.info("Creating RestrictionManager");
		loadRestrictions();
	}

	/**
	 * Returns a map (holding property names and annotation infos) of annotations for a specified class
	 * 
	 * @param clazz
	 *            the class
	 * @return the map of annotations for the specified class on success or <code>null</code> if no annotations could be found for the specified class
	 */
	public Map<String, ColibriAnnotationInfo<UIDisplay>> getAnnotations(Class<?> clazz) {
		return searchFieldMap.get(clazz);
	}

	/**
	 * Loads the restrictions
	 */
	private void loadRestrictions() {
		try {
			logger.info("Loading restrictions");
			searchFieldMap = new HashMap<Class<?>, Map<String, ColibriAnnotationInfo<UIDisplay>>>();
			// get the ear path
			AnnotationLoader annotationLoader = new AnnotationLoader();
			List<ColibriAnnotationInfo<UIDisplay>> searchFieldInfos = annotationLoader.getAnnotations(UIDisplay.class);
			for (ColibriAnnotationInfo<UIDisplay> annotationInfo : searchFieldInfos) {
				String scope = annotationInfo.getAnnotation().scope();
				if (!scope.isEmpty() && !scopeProvider.isEnabled(scope)) {
					continue; // a column of a scope this installation doesn't have
				}
				Map<String, ColibriAnnotationInfo<UIDisplay>> annotations = searchFieldMap.get(annotationInfo.getDeclaringClass());
				if (annotations == null) {
					annotations = new HashMap<String, ColibriAnnotationInfo<UIDisplay>>();
				}
				annotations.put(annotationInfo.getName(), annotationInfo);
				searchFieldMap.put(annotationInfo.getDeclaringClass(), annotations);
			}
		} catch (Exception e) {
			logger.error("Error loading restrictions", e);
		}
	}
}