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

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * The help sites of scopes that are not enabled on every deployment (scripts/build-doc-site.sh builds each as a
 * site of its own below /docs/; they come with a private part, which names them in {@code colibri.help.scope-sites}
 * as {@code folder:scope}). The image ships them always; where the scope is not among
 * {@code colibri.scopes.enabled}, its site answers 404 for everybody, ahead of the static content. Where it is
 * enabled, the rule of /docs/* applies (application.properties).
 */
@ApplicationScoped
public class HelpSites {

    private static final Logger log = LogManager.getLogger(HelpSites.class);


    /** The answer of a closed site, so that a browser shows a sentence instead of an error page. */
    static final String NOT_AVAILABLE = "This help is not available on this installation.";

    @ConfigProperty(name = "colibri.scopes.enabled", defaultValue = "")
    String scopesEnabled;

    @ConfigProperty(name = "colibri.help.scope-sites")
    Optional<List<String>> scopeSites;

    void registerRoutes(@Observes Router router) {
        sites(scopeSites.orElse(List.of())).forEach((folder, scope) -> {
            if (!isEnabled(scopesEnabled, scope)) {
                log.info("Help site /docs/" + folder + "/ closed: scope " + scope + " is not enabled");
                router.route("/docs/" + folder + "*").order(-100).handler(ctx -> ctx.response().setStatusCode(404)
                        .putHeader("Content-Type", "text/plain; charset=utf-8").end(NOT_AVAILABLE));
            }
        });
    }

    /** The entries {@code folder:scope} as folder below /docs/ = the scope it documents. */
    public static Map<String, String> sites(List<String> entries) {
        Map<String, String> sites = new LinkedHashMap<>();
        for (String entry : entries) {
            int colon = entry.indexOf(':');
            if (colon <= 0 || colon == entry.length() - 1) {
                throw new IllegalArgumentException("colibri.help.scope-sites: expected folder:scope, got " + entry);
            }
            sites.put(entry.substring(0, colon).trim(), entry.substring(colon + 1).trim().toLowerCase());
        }
        return sites;
    }

    /** Whether a scope is enabled by the setting: an empty setting enables every scope, as for the modules. */
    public static boolean isEnabled(String setting, String scope) {
        if (setting == null || setting.isBlank()) {
            return true;
        }
        return Arrays.stream(setting.split(",")).map(s -> s.trim().toLowerCase()).anyMatch(scope::equals);
    }
}
