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

import static org.omnifaces.util.Messages.addGlobalError;
import static org.omnifaces.util.Messages.addGlobalFatal;
import static org.omnifaces.util.Messages.addGlobalInfo;
import static org.omnifaces.util.Messages.addGlobalWarn;
import static org.omnifaces.util.Messages.createError;
import static org.omnifaces.util.Messages.createFatal;
import static org.omnifaces.util.Messages.createInfo;
import static org.omnifaces.util.Messages.createWarn;

import com.proclos.colibriweb.tags.TagSelection;
import com.proclos.colibriweb.tags.ITaggable;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.Redirect;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.undo.UndoRecorder;

import io.quarkus.logging.Log;
import io.quarkus.security.UnauthorizedException;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.transaction.Transactional;

public abstract class EntityController<T extends IBaseEntity> implements IEntityController<T> {

	@Inject
	protected Security security;

	@Inject
	protected UserSession userSession;

	@Inject
	protected EntityManager entityManager;

	private T instance;
	private transient TagSelection tagSelection;

	protected AtomicLong idGenerator = new AtomicLong(-1);

	@Override
	public void create() {
		initialize();
	}

	public ColibriUser getCurrentUser() {
		return userSession.getCurrentUser();
	}

	@Override
	public T getInstance() {
		return instance;
	}

	public void clearInstance() {
		instance = null;
		clear();
	}

	@Override
	public void setInstance(T instance) {
		this.instance = instance;
	}

	public abstract Class<T> getEntityClass();

	@Override
	@Transactional
	public T createNewInstance(Consumer<T> entityInitializer) {
		preCreateSecurityCheck();
		clearInstance();
		try {
			instance = getEntityClass().getDeclaredConstructor().newInstance();
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		if (entityInitializer != null) {
			entityInitializer.accept(instance);
		}
		setNewInstanceProperties();
		instanceSelected();
		return instance;
	}

	public String getCreatedMessage() {
		return Messages.message(getCreatedMessageValue());
	}

	public String getDeletedMessage() {
		return Messages.message(getDeletedMessageValue());
	}

	public String getUpdatedMessage() {
		return Messages.message(getUpdatedMessageValue());
	}

	@Override
	@Transactional
	public String persist() {
		prePersistSecurityCheck(instance);
		UndoRecorder.touch(instance); // before anything of it is written
		setPersistProperties();
		ColibriUser currentUser = getEntityManager().find(ColibriUser.class, getCurrentUser().getId());
		if (instance.getCreator() == null) {
			instance.setCreator(currentUser);
		}
		instance = HibernateUtil.checkMerge(entityManager, instance);
		instance.setModificator(currentUser);
		instance.initialize(2);
		handleInstanceChanged();
		instancePersisted();
		return getPersistedOutcome();
	}

	@Override
	@Transactional
	public void setId(Long id) {
		if (id != null) {
			select(id);
		} else if (createsWithoutId() && allowCreation()) {
			createNewInstance(null);
		} else {
			redirectToList();
		}
	}

	/**
	 * Whether the edit page opened without an id starts a new entity: the list's create button goes there
	 * ({@code IModule.create()}). Pages whose entities are made elsewhere (Views and dashboards in the KJUB project,
	 * executions by a run, stores by a load) say no; they, and a creation the user may not do (an ETL component without
	 * an active project), send the user to the page's list instead of failing on an empty entity.
	 */
	protected boolean createsWithoutId() {
		return true;
	}

	/** The list beside the page being opened: {@code /ETL/extract/edit.xhtml} → {@code /ETL/extract/list.xhtml}. */
	protected void redirectToList() {
		FacesContext context = FacesContext.getCurrentInstance();
		String viewId = context != null && context.getViewRoot() != null ? context.getViewRoot().getViewId() : null;
		if (viewId == null || viewId.lastIndexOf('/') <= 0) {
			throw new UnauthorizedException("Not allowed to create new instance");
		}
		Redirect.redirect(viewId.substring(0, viewId.lastIndexOf('/')) + "/list.xhtml");
	}

	@Override
	public Long getId() {
		return instance != null ? instance.getId() : null;
	}

	protected Long getRequestParameterLong(String name) {
		FacesContext context = FacesContext.getCurrentInstance();
		if (context == null) {
			return null;
		}
		String value = context.getExternalContext().getRequestParameterMap().get(name);
		if (value == null || value.isEmpty()) {
			return null;
		}
		try {
			return Long.valueOf(value);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	@Override
	@Transactional
	public String select(Long id) {
		try {
			preSelect();
			preSelectSecurityCheck(id);
			clearInstance();
			instance = entityManager.find(getEntityClass(), id);
			if (instance == null) { // an old link, or deleted meanwhile
				if (FacesContext.getCurrentInstance() == null) {
					throw new UnauthorizedException(getEntityClass().getSimpleName() + " " + id + " does not exist");
				}
				redirectToList();
				return null;
			}
			Log.info("Starting to initialize...");
			getInstance().initialize(2);
			postSelectSecurityCheck(getInstance());
			instanceSelected();
			return getSelectedOutcome();
		} catch (UnauthorizedException e) {
			clearInstance();
			throw e;
		}
	}

	/**
	 * Adds a new error message to the faces messages
	 * 
	 * @param messageId the messageId to use
	 */
	protected void addErrorMessage(String messageId) {
		addGlobalError(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Adds a new fatal message to the faces messages
	 * 
	 * @param messageId the messageId to use
	 */
	protected void addFatalMessage(String messageId) {
		addGlobalFatal(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Adds a new info message to the faces messages
	 * 
	 * @param messageId the messageId to use
	 */
	protected void addInfoMessage(String messageId) {
		addGlobalInfo(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Adds a new warn message to the faces messages
	 * 
	 * @param messageId the messageId to use
	 */
	protected void addWarnMessage(String messageId) {
		addGlobalWarn(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Creats a new error message
	 * 
	 * @param messageId the message id
	 * @return the created error message
	 */
	protected FacesMessage createErrorMessage(String messageId) {
		return createError(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Creats a new fatal message
	 * 
	 * @param messageId the message id
	 * @return the created fatal message
	 */
	protected FacesMessage createFatalMessage(String messageId) {
		return createFatal(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Creats a new info message
	 * 
	 * @param messageId the message id
	 * @return the created info message
	 */
	protected FacesMessage createInfoMessage(String messageId) {
		return createInfo(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Creates a message key
	 * 
	 * @param messageId the message id to use
	 * @return the created message key
	 */
	protected String createMessageKey(String messageId) {
		if (getMessageKeyPrefixValue() != null) {
			return getMessageKeyPrefixValue() + "." + messageId;
		}
		return messageId;
	}

	/**
	 * Performs a security check for the creation of a new instance
	 * 
	 * @throws AuthorizationException if the logged-in user is not authorized to create a new instance
	 */
	protected void createNewInstanceSecurityCheck() throws UnauthorizedException {
		security.checkRestriction(Security.MANAGE);
	}

	/**
	 * Creats a new warn message
	 * 
	 * @param messageId the message id
	 * @return the created warn message
	 */
	protected FacesMessage createWarnMessage(String messageId) {
		return createWarn(Messages.message(createMessageKey(messageId)));
	}

	/**
	 * Returns the default created message value
	 * 
	 * @return the default created message value
	 */
	protected String getCreatedMessageValue() {
		return "successfullyCreated";
	}

	/**
	 * Returns the default deleted message value
	 * 
	 * @return the default deleted message value
	 */
	protected String getDeletedMessageValue() {
		return "successfullyDeleted";
	}

	/**
	 * Returns the message key prefix value for this entity home class. This default implementation returns <code>null</code>. Subclasses may override
	 * 
	 * @return the message key prefix value for this entity home class
	 */
	protected String getMessageKeyPrefixValue() {
		return null;
	}

	/**
	 * Returns a string value after a "persisted event". This value is intended to be passed to the navigation handler.<br>
	 * Subclasses may override
	 * 
	 * @return the string value of the "persisted event"
	 */
	/** The tag input of the object this controller edits (tagsInput.xhtml). */
	public TagSelection getTagSelection() {
		if (tagSelection == null) {
			tagSelection = new TagSelection(this::taggable, this::tagsChanged);
		}
		return tagSelection;
	}

	/** The object whose tags the tag input edits: the instance, or an editor's working copy of it. */
	protected ITaggable taggable() {
		return getInstance() instanceof ITaggable t ? t : null;
	}

	/** Called when the tag input changed the tags. */
	protected void tagsChanged() {
	}

	protected String getPersistedOutcome() {
		return null;
	}

	/**
	 * Returns a string value after a "selected event". This value is intended to be passed to the navigation handler.<br>
	 * Subclasses may override
	 * 
	 * @return the string value of the "selected event"
	 */
	protected String getSelectedOutcome() {
		return null;
	}

	/**
	 * Returns the default updated message value
	 * 
	 * @return the default updated message value
	 */
	protected String getUpdatedMessageValue() {
		return "successfullyUpdated";
	}

	/**
	 * Returns a string value after a "updated event". This value is intended to be passed to the navigation handler.<br>
	 * Subclasses may override
	 * 
	 * @return the string value of the "updated event"
	 */
	protected String getUpdatedOutcome() {
		return "updated";
	}

	/**
	 * Handles the change of the current instance. This method is called on persist, update
	 */
	protected void handleInstanceChanged() {
	}

	/**
	 * Initializes this component. This method is called when the component is created
	 */
	protected void initialize() {
	}

	/**
	 * This method is fired after the current instance has been persisted or updated. Subclasses may override
	 */
	protected void instancePersisted() {
		String saved = com.proclos.colibriweb.util.UiNames.entity(getEntityClass()) + " saved";
		if (!UndoRecorder.message(getInstance(), saved)) { // else the bar with Undo says it (UndoBar)
			addInfoMessage(saved);
		}
	}

	/**
	 * False, with the message, when the entity was changed elsewhere since this editor read it (an undo, the API, an AI
	 * assistant, another editor): an editor's save writes its whole state and would overwrite that unnoticed. Every change
	 * raises the version. The editors ask it before they save.
	 */
	protected boolean unchangedElsewhere() {
		if (!(getInstance() instanceof BaseEntity loaded) || loaded.getId() == null || loaded.isNew() || entityManager.contains(loaded)) {
			return true;
		}
		List<Integer> stored = entityManager.createQuery("select e.version from " + getEntityClass().getSimpleName() + " e where e.id = :id", Integer.class)
				.setParameter("id", loaded.getId()).setFlushMode(FlushModeType.COMMIT).getResultList();
		String entity = com.proclos.colibriweb.util.UiNames.entity(getEntityClass());
		if (stored.isEmpty()) {
			refuseSave("Not saved: the " + entity + " does not exist any more, it was deleted since you opened it. Recent changes in the page header can bring it back.");
			return false;
		}
		if (java.util.Objects.equals(stored.get(0), loaded.getVersion())) {
			return true;
		}
		refuseSave("Not saved: the " + entity + " was changed elsewhere since you opened it (an undo, an AI assistant, the API or another editor; version "
				+ loaded.getVersion() + ", now " + stored.get(0) + "). Reload it and make your changes again.");
		return false;
	}

	private void refuseSave(String message) {
		com.proclos.colibriweb.undo.UndoBar.hide();
		addGlobalError(message);
		org.apache.logging.log4j.LogManager.getLogger(getClass()).info(message);
	}

	/**
	 * This method is called after an item has been selected. Subclasses may implement their own logic here.<br>
	 * This default implementation does nothing
	 * 
	 * @see #select(Object)
	 */
	protected void instanceSelected() {
		clear();
	}

	/**
	 * Performs a security check for a specified entity object
	 * 
	 * @param id the entity object to check
	 * @throws AuthorizationException if the logged-in user is not authorized to select the specified entity object
	 */
	protected void postSelectSecurityCheck(T instance) throws UnauthorizedException {
		if (instance != null) {
			security.checkRestriction(instance, Security.VIEW);
		}
	}

	public boolean allowCreation() {
		return security.hasPermission(Security.MANAGE);
	}

	protected void preCreateSecurityCheck() throws UnauthorizedException {
		if (!allowCreation()) {
			throw new UnauthorizedException("Not allowed to create new instance");
		}
	}

	protected void preSelect() {
	}

	/**
	 * Performs a security check for a specified id
	 * 
	 * @param id the id to check
	 * @throws AuthorizationException if the logged-in user is not authorized to select the specified entity object
	 */
	protected void preSelectSecurityCheck(Object id) throws UnauthorizedException {
	}

	protected void prePersistSecurityCheck(T instance) throws UnauthorizedException {
		if (instance != null) {
			security.checkRestriction(instance, Security.MANAGE);
		}
	}

	@Override
	public boolean isManaged() {
		return instance != null;
	}

	/**
	 * Refreshs the current instance, if it is managed
	 */
	protected void refreshInstance() {
		if (isManaged() && entityManager.contains(getInstance())) {
			entityManager.refresh(getInstance());
		}
	}

	/**
	 * Sets properties on a newly created instance. This method is called during the {@link #createNewInstance()} process. Subclasses may implement their own logic here
	 * <p>
	 * This default implementation does nothing
	 */
	protected void setNewInstanceProperties() {
		if (getCurrentUser() != null) {
			getInstance().setCreator(getEntityManager().find(ColibriUser.class, getCurrentUser().getId()));
		}
	}

	/**
	 * Sets properties to the current instance before it is persisted or updated. Sublcasses may override
	 */
	protected void setPersistProperties() {
	}

	public void redirect(String viewId) {
		Redirect.redirect(viewId);
	}

	@Override
	public void clear() {
	}

	public EntityManager getEntityManager() {
		return entityManager;
	}
}
