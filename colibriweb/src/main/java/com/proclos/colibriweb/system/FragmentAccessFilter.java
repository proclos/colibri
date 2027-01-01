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
package com.proclos.colibriweb.system;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Answers 404 to a request that names a page fragment instead of a page, so that no fragment renders outside the page that checks its scope. Only
 * the pages check their scope ({@code takeScope} in their {@code f:metadata}); the Facelets files they include
 * ({@code …/elements/…}, {@code …/panels/…}, {@code …/common/…}, {@code /layout/…}, the templates under
 * {@code /resources/…}) lie under the web root too, and the Faces servlet would render them for any signed-in user,
 * with whatever session beans they name. Includes and templates are resolved inside Facelets, not as requests, so
 * they don't pass here; the filter is mapped to requests only (web.xml), not to forwards such as the error page.
 */
public class FragmentAccessFilter extends HttpFilter {

	private static final long serialVersionUID = 1L;
	private static final Logger log = LogManager.getLogger(FragmentAccessFilter.class);

	/** Folder names that hold fragments, at any depth. */
	private static final Set<String> FRAGMENT_FOLDERS = Set.of("elements", "panels", "common", "templates", "tags");
	/** Top-level folders that hold only fragments and templates. */
	private static final Set<String> FRAGMENT_ROOTS = Set.of("layout", "resources", "web-inf", "meta-inf");

	/** Whether the path (servlet path plus path info, as the Faces servlet sees it) names a Faces view that is a fragment. */
	static boolean isFragment(String path) {
		if (path == null) {
			return false;
		}
		String p = path.toLowerCase(Locale.ROOT);
		int params = p.indexOf(';');
		if (params >= 0) {
			p = p.substring(0, params);
		}
		if (!p.endsWith(".xhtml") && !p.endsWith(".jsf")) {
			return false; // static resources and other servlets
		}
		if (p.startsWith("/jakarta.faces.resource/")) {
			return false; // Faces resources (scripts, stylesheets) carry the servlet's extension and any folder in their name
		}
		String[] segments = p.split("/+");
		boolean first = true;
		for (int i = 0; i < segments.length - 1; i++) { // the folders, not the file
			String s = segments[i];
			if (s.isEmpty()) {
				continue;
			}
			if ((first && FRAGMENT_ROOTS.contains(s)) || FRAGMENT_FOLDERS.contains(s)) {
				return true;
			}
			first = false;
		}
		return false;
	}

	@Override
	protected void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws IOException, ServletException {
		String path = request.getServletPath() + (request.getPathInfo() != null ? request.getPathInfo() : "");
		if (isFragment(path)) {
			log.warn("Direct request for the page fragment " + path + " refused (user "
					+ (request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : "?") + ")");
			response.sendError(HttpServletResponse.SC_NOT_FOUND);
			return;
		}
		chain.doFilter(request, response);
	}
}
