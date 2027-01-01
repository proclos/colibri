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

package com.proclos.colibriweb.undo;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.ApiException;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.undo.ObjectChange.Source;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ClientProxy;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.lifecycle.ClientWindow;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * The bar at the bottom of the page after a save or delete, with Undo, and after an undo with Redo; one per browser tab (client
 * window), and it survives the redirect after a save. Also the place where the web interface runs undo and redo: from the
 * bar, the button in the editors and the recent changes.
 */
@Named("undoBar")
@SessionScoped
public class UndoBar implements Serializable {

	private static final long serialVersionUID = 1L;

	/** How long the bar stays; the pointer or the focus on it holds it (component.js). */
	private static final Duration LIFE = Duration.ofSeconds(10);

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

	/**
	 * @param change null for a notice without a button
	 * @param redo   the bar offers Redo, not Undo
	 */
	private record Shown(Long change, String text, boolean redo, Instant at) implements Serializable {
	}

	private final Map<String, Shown> shown = new ConcurrentHashMap<>();

	@Inject
	transient UndoService undoService;

	@Inject
	transient UserSession userSession;

	/**
	 * After the commit of a save in the web interface: the bar for its change, or the plain message when nothing was recorded,
	 * or in the bar the {@code problem} when it should have been.
	 */
	static void saved(Long change, String title, String message, String problem) {
		FacesContext faces = FacesContext.getCurrentInstance();
		if (faces == null) {
			return;
		}
		UndoBar bar = ClientProxy.unwrap(Arc.container().instance(UndoBar.class).get());
		if (change != null && bar.isAvailable()) {
			bar.shown.put(window(), new Shown(change, title, false, Instant.now()));
		} else if (problem != null && bar.isAvailable()) {
			String text = (message == null ? "Done" : message) + ". This change can't be undone: " + problem + ".";
			bar.shown.put(window(), new Shown(null, text, false, Instant.now())); // in the bar: a message is lost by the redirect after a save
		} else if (message != null) {
			faces.addMessage(null, new FacesMessage(FacesMessage.SEVERITY_INFO, message, message));
		}
	}

	/** The bar of an earlier save goes: this one was refused. */
	public static void hide() {
		if (FacesContext.getCurrentInstance() != null) {
			ClientProxy.unwrap(Arc.container().instance(UndoBar.class).get()).close();
		}
	}

	private static String window() {
		ClientWindow window = FacesContext.getCurrentInstance().getExternalContext().getClientWindow();
		return window == null || window.getId() == null ? "" : window.getId();
	}

	/** Whether the user can take back changes here: in the ETL and KJUB, with the permission to manage. */
	public boolean isAvailable() {
		ColibriUser user = userSession.getCurrentUser();
		ColibriScope scope = userSession.getCurrentScope();
		return user != null && scope != null && (UndoService.ETL.equals(scope.getName()) || UndoService.KJUB.equals(scope.getName()))
				&& ApiSupport.hasPermission(user, scope, Security.MANAGE);
	}

	private Shown current() {
		Shown s = shown.get(window());
		return s == null || s.at().plus(LIFE).isBefore(Instant.now()) ? null : s;
	}

	public boolean isVisible() {
		return current() != null;
	}

	public String getText() {
		Shown s = current();
		return s == null ? null : s.text();
	}

	public Long getChange() {
		Shown s = current();
		return s == null ? null : s.change();
	}

	public boolean isRedo() {
		Shown s = current();
		return s != null && s.redo();
	}

	/** When this bar appeared, in milliseconds: the page tells by it a new bar from the same one rendered again. */
	public long getAt() {
		Shown s = current();
		return s == null ? 0 : s.at().toEpochMilli();
	}

	/** Milliseconds the bar stays from now on. */
	public long getRemaining() {
		Shown s = current();
		return s == null ? 0 : Math.max(0, Duration.between(Instant.now(), s.at().plus(LIFE)).toMillis());
	}

	public void close() {
		shown.remove(window());
	}

	/** Undo of the change in the request parameter {@code change}, or its redo with the parameter {@code redo}. */
	public void run() {
		FacesContext faces = FacesContext.getCurrentInstance();
		Map<String, String> parameters = faces.getExternalContext().getRequestParameterMap();
		close();
		if (!isAvailable()) {
			return;
		}
		boolean redo = Boolean.parseBoolean(parameters.get("redo"));
		try {
			Long id = Long.valueOf(parameters.get("change"));
			ColibriUser user = userSession.getCurrentUser();
			String scope = userSession.getCurrentScope().getName();
			UndoService.Done done = redo ? undoService.redo(user, scope, id, Source.WEB) : undoService.undo(user, scope, id, Source.WEB);
			shown.put(window(), new Shown(id, (redo ? "Repeated: " : "Undone: ") + words(done, redo), !redo, Instant.now()));
			PrimeFaces.current().executeScript("undoBar.reload();"); // everything on the page may show the former state
		} catch (ApiException | NumberFormatException e) {
			faces.addMessage(null, new FacesMessage(FacesMessage.SEVERITY_WARN, e.getMessage(), e.getMessage()));
		}
	}

	private static String words(UndoService.Done done, boolean redo) {
		String of = " of " + time(done.change().getAt());
		return switch (done.change().getItems().get(0).getAction()) {
		case CREATED -> done.title() + (redo ? " is there again." : " is removed again.");
		case DELETED -> done.title() + (redo ? " is deleted again." : " is back.");
		default -> done.title() + (redo ? ", your change" + of + "." : " is as before your change" + of + ".");
		};
	}

	/** "14:05" today, with the date before today. */
	static String time(Instant at) {
		var local = at.atZone(ZoneId.systemDefault());
		return local.format(local.toLocalDate().equals(LocalDate.now()) ? TIME : DAY);
	}
}
