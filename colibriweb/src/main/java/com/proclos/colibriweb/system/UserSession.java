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

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.jboss.logging.Logger;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.entity.olap.UserSetting;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.IEntityController;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.user.UserEditor;
import com.proclos.colibriweb.service.HttpSessionManager;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ConfigProxy;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;

import io.quarkus.arc.Arc;
import io.quarkus.arc.Unremovable;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpSession;
import jakarta.transaction.Transactional;

@Unremovable
@Named("userSession")
@SessionScoped
public class UserSession {

	@Inject
	private SecurityIdentity identity;

	@Inject
	private EntityManager entityManager;

	@Inject
	private ScopeProvider scopeProvider;

	@Inject
	private ModuleConfigProvider configProvider;

	@Inject
	private Instance<UserEditor> editorProvider;

	@Inject
	private UserSessionProvider userSessionProvider;

	@Inject
	private HttpSession httpSession;

	@Inject
	private Logger log;

	private UserEditor editor;

	private ColibriScope currentScope;

	private Map<String, UserSetting> settings = null;

	private ColibriUser currentUser;
	private volatile boolean currentUserInitializing = false;

	private List<ColibriScope> availableScopes = null;

	private Map<ColibriScope, List<ModuleConfig>> navigableModuleConfigs = new HashMap<>();
	private Map<ColibriScope, List<ModuleConfig>> administrableModuleConfigs = new HashMap<>();

	private PanelHelper activeExecutionsPanel = null;

	/** A plain page: it must work for a user without any scope. */
	private static final String NO_ACCESS_PAGE = "/noaccess.html";

	public ColibriUser getCurrentUser() {
		synchronized (this) {
			if (currentUser != null) {
				return currentUser;
			}
			if (currentUserInitializing) {
				throw new RuntimeException("Transaction in progress. Please retry.");
			}
			currentUserInitializing = true;
		}
		try {
			initializeCurrentUser();
			return currentUser;
		} catch (RuntimeException e) {
			currentUser = null; // a login that failed halfway must not go on with the roles stored at the last one
			throw e;
		} finally {
			currentUserInitializing = false;
		}
	}

	public void initializeCurrentUser() {
		if (currentUser != null) {
			return;
		}
		QuarkusTransaction.requiringNew().run(() -> {
			log.info("Starting user init.");
			String username = identity.getPrincipal().getName();
			currentUser = ColibriUser.findByUsername(entityManager, username);
			currentUser = userSessionProvider.syncUser(currentUser, identity);
			if (currentUser != null && currentUser.getId() != null) {
				currentUser = entityManager.find(ColibriUser.class, currentUser.getId());
			}
			if (currentUser != null) {
				currentUser.initialize(2);
			}
		});
		log.info("User init done.");
		if (getAvailableScopes().isEmpty()) {
			log.warnf("User %s has no role in any scope of this installation: sent to %s", currentUser.getUsername(), NO_ACCESS_PAGE);
		}
		getUserEditor().setInstance(currentUser);
		HttpSessionManager.getInstance().addSession(httpSession.getId(), currentUser.getUsername());
	}

	/**
	 * The scope of the request: the scope of its page (its top folder ETL, KJUB, PAD or PORTAL), unless the request set
	 * one itself; outside a page (REST, jobs, pages of no scope) the session's last one. The session's value alone was
	 * wrong for ajax requests: a page takes its scope (takeScope in a preValidate event) only on full requests, so a
	 * filter change in a portal tab ran in the scope of the page last loaded in another tab, or before a Back.
	 */
	public ColibriScope getCurrentScope() {
		ColibriScope requestScope = requestScope();
		if (requestScope != null) {
			return requestScope;
		}
		if (currentScope == null) {
			List<ColibriScope> available = getAvailableScopes();
			if (available.size() > 0) {
				currentScope = available.get(0);
			}
		}
		return currentScope;
	}

	public void setCurrentScope(ColibriScope currentScope) {
		this.currentScope = currentScope;
		FacesContext context = FacesContext.getCurrentInstance();
		if (context != null) {
			context.getAttributes().put(REQUEST_SCOPE_SET, currentScope); // the rest of this request runs in it
		}
	}

	private static final String REQUEST_SCOPE_SET = UserSession.class.getName() + ".scopeSet";

	private static final String REQUEST_PAGE_SCOPE = UserSession.class.getName() + ".pageScope:";

	private ColibriScope requestScope() {
		FacesContext context = FacesContext.getCurrentInstance();
		if (context == null) {
			return null;
		}
		Map<Object, Object> attributes = context.getAttributes();
		if (attributes.get(REQUEST_SCOPE_SET) instanceof ColibriScope set) {
			return set;
		}
		UIViewRoot root = context.getViewRoot();
		String viewId = root != null ? root.getViewId() : null;
		if (viewId == null) {
			return null;
		}
		String key = REQUEST_PAGE_SCOPE + viewId;
		if (!attributes.containsKey(key)) {
			attributes.put(key, pageScope(viewId));
		}
		return (ColibriScope) attributes.get(key);
	}

	/** The scope of a page by its top folder; null for pages of no scope (error pages, /common, /system). */
	private ColibriScope pageScope(String viewId) {
		String[] parts = viewId.split("/");
		if (parts.length < 3) {
			return null;
		}
		Integer id = switch (parts[1]) {
		case "ETL" -> ScopeProvider.ETL;
		case "KJUB" -> ScopeProvider.KJUB;
		case "PAD" -> ScopeProvider.PAD;
		case "PORTAL" -> ScopeProvider.PORTAL;
		default -> null;
		};
		if (id == null) {
			return null;
		}
		try {
			return scopeProvider.getScopeById(id);
		} catch (java.util.NoSuchElementException e) {
			return null; // a scope this installation has not configured
		}
	}

	public void setCurrentScope(int scopeNum) {
		setCurrentScope(getAvailableScopes().get(scopeNum));
	}

	public String getHostname() {
		try {
			return InetAddress.getLocalHost().getHostName();
		} catch (UnknownHostException e) {
			return "Unknown";
		}
	}

	public String getHostIP() {
		try {
			return InetAddress.getLocalHost().getHostAddress();
		} catch (UnknownHostException e) {
			return "Unknown";
		}
	}

	private EntityManager getEntityManager() {
		return entityManager;
	}

	@Transactional
	public Map<String, UserSetting> getSettings() {
		if (settings == null) {
			settings = new HashMap<>();
			ColibriUser user = getCurrentUser();

			// --- load UserSettings --------------------
			List<UserSetting> ust = getEntityManager().createQuery("from UserSetting f where f.user.id = :id", UserSetting.class)
					.setParameter("id", user.getId()).getResultList();
			for (UserSetting us : ust) {
				settings.put(us.getSetId(), us);
			}
		}
		return settings;
	}

	@Transactional
	public void addToUserSetting(String id) {
		if (!getSettings().containsKey(id)) {
			ColibriUser user = ColibriUser.findById(getCurrentUser().getId());
			UserSetting uf = new UserSetting(user, id);
			getEntityManager().persist(uf);
			getEntityManager().flush();
			settings.put(uf.getSetId(), uf);
		}
	}

	@Transactional
	public void removeFromSettings(String id) {
		if (getSettings().containsKey(id)) {
			UserSetting uf = getSettings().remove(id);
			settings.remove(id);
			uf = HibernateUtil.checkMerge(getEntityManager(), uf);
			getEntityManager().remove(uf);
			getEntityManager().flush();
		}
	}

	@Transactional
	public void changeSetting(String id, String value) {
		UserSetting uf;
		if (!getSettings().containsKey(id)) {
			ColibriUser user = ColibriUser.findById(getCurrentUser().getId());
			uf = new UserSetting(user, id, value);
			getEntityManager().persist(uf);
		} else {
			uf = getSettings().get(id);
			uf = getEntityManager().find(UserSetting.class, uf.getId()); // reload any changes
			getEntityManager().refresh(uf);
			uf.setSetValue(value);
		}
		getEntityManager().flush();
		settings.put(uf.getSetId(), uf);
	}

	public Boolean isExpanded(String id) {
		return getSettings().containsKey(id);
	}

	public void setSettings(Map<String, UserSetting> settings) {
		this.settings = settings;
	}

	public List<ColibriScope> getAvailableScopes() {
		if (availableScopes != null) {
			return availableScopes;
		}
		// Requests of a session run in parallel: only a finished list is shared, and none from a user still being synced
		// by a login (read before the user, so a login ending meanwhile counts as still running).
		boolean userSynced = !currentUserInitializing;
		List<ColibriScope> scopes = new ArrayList<>();
		for (ColibriRole r : getCurrentUser().getRoles()) {
			ColibriScope s = scopeProvider.getScopeByName(r.getScope());
			if (s != null && !scopes.contains(s)) {
				scopes.add(s);
			}
		}
		scopes.sort((s1, s2) -> s1.getId().compareTo(s2.getId()));
		if (userSynced) {
			availableScopes = scopes;
		}
		return scopes;
	}

	public String getLandingPage() {
		ColibriScope current = getCurrentScope();
		if (current != null && current.getLandingPage() != null) {
			return current.getLandingPage();
		}
		if (current != null && current.getDefaultModule() != null) {
			ModuleConfig defaultModuleConfig = configProvider.getModuleConfig(current.getName(), ConfigProxy.getModuleName(current.getDefaultModule()));
			return defaultModuleConfig.getPath() + "/list.xhtml";
		}
		return NO_ACCESS_PAGE;
	}

	public void redirectToLandingPage() {
		Redirect.redirect(getLandingPage());
	}

	public String tryRedirectToLandingPage() {
		String result = getLandingPage();
		Redirect.redirect(getLandingPage());
		return result;
	}

	public void redirectToScope(ColibriScope newScope) {
		ColibriScope current = getCurrentScope();
		if (current != null && current.getDefaultModule() != null) {
			IModule<?> module = (IModule<?>) Arc.container().instance(ConfigProxy.getModuleName(current.getDefaultModule())).get();
			module.clear();
		}
		setCurrentScope(newScope);
		redirectToLandingPage();
	}

	public boolean isNavigable(ConfigProxy p) {
		if (p.navigable) {
			if (StringUtils.isNotBlank(p.permission)) {
				return Security.instance().hasPermission(p.permission);
			}
			return true;
		}
		return false;
	}

	public List<ModuleConfig> getNavigableModulesConfig() {
		List<ModuleConfig> result = navigableModuleConfigs.get(getCurrentScope());
		if (result == null) {
			result = new ArrayList<>();
			List<ConfigProxy> proxyList = getCurrentScope().getModuleConfig().values().stream().filter(this::isNavigable).collect(Collectors.toList());
			for (ConfigProxy p : proxyList) {
				result.add(configProvider.getModuleConfig(getCurrentScope().getName(), p.getModuleName()));
			}
			navigableModuleConfigs.put(getCurrentScope(), result);
		}
		return result;
	}

	public List<ModuleConfig> getAdministrableModuleConfig() {
		List<ModuleConfig> result = administrableModuleConfigs.get(getCurrentScope());
		if (result == null) {
			result = new ArrayList<>();
			List<ConfigProxy> proxyList = getCurrentScope().getModuleConfig().values().stream().filter(c -> c.administrable).collect(Collectors.toList());
			for (ConfigProxy p : proxyList) {
				result.add(configProvider.getModuleConfig(getCurrentScope().getName(), p.getModuleName()));
			}
			administrableModuleConfigs.put(getCurrentScope(), result);
		}
		return result;
	}

	@PostConstruct
	protected void init() {
	}

	public IEntityController<ColibriUser> getUserEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	public PanelHelper getActiveExecutionsPanel() {
		if (activeExecutionsPanel == null) {
			activeExecutionsPanel = new PanelHelper(false, null, "activeExecutions", "activeExecutions");
		}
		return activeExecutionsPanel;
	}

	public void setActiveExecutionsPanel(PanelHelper activeExecutionsPanel) {
		this.activeExecutionsPanel = activeExecutionsPanel;
	}

}
