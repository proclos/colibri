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

import static org.omnifaces.util.Messages.createError;

import com.proclos.colibriweb.rules.NamingRules.NameProblem;
import com.proclos.colibriweb.rules.NamingRules;


import java.util.List;

import io.quarkus.arc.Arc;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.validator.ValidatorException;
import jakarta.persistence.EntityManager;

public class ValidationUtil {

	/** JSF side of {@link NamingRules}: a problem becomes the ValidatorException the editors throw. */
	public static void check(NameProblem problem) throws ValidatorException {
		if (problem != null) {
			throw new ValidatorException(createError(problem.message()));
		}
	}

	/** The request's EntityManager, for validators living in plain (non-CDI) editor classes. */
	public static EntityManager entityManager() {
		return Arc.container().instance(EntityManager.class).get();
	}
		
		
	/**
	 * Refuses a name another entity has. {@code jpql} selects those entities, comparing {@code lower(name) = :value} (not
	 * {@code like}: "_" and "%" in a name are no wildcards); {@code currentName} is the entity's own name, which it may keep.
	 * Reads at most one row.
	 */
	public static void requireUnique(String jpql, String name, String currentName, String message) throws ValidatorException {
		if (name == null || (currentName != null && name.equalsIgnoreCase(currentName))) {
			return;
		}
		List<?> found = entityManager().createQuery(jpql).setParameter("value", name.toLowerCase()).setMaxResults(1).getResultList();
		if (!found.isEmpty()) {
			throw new ValidatorException(new FacesMessage(FacesMessage.SEVERITY_ERROR, message, message));
		}
	}

	public static void checkInvalidETLCharacters(String name) throws ValidatorException {
		String messageId = "Name invalid: May not contain the following characters: .&<>\"\'";
		if (name.contains("&") || name.contains(".") || name.contains("<") || name.contains(">") || name.contains("\"") || name.contains("\'")) {
			throw new ValidatorException(createError(messageId));
		}
	}
	
	public static void checkInvalidOLAPCharacters(String name) throws ValidatorException {
		String messageId = "Name invalid: May not contain the following characters: .&<>\"\'";
		if (name.contains("&") || name.contains("<") || name.contains(">") || name.contains("\"") || name.contains("\'")) {
			throw new ValidatorException(createError(messageId));
		}
	}

}
