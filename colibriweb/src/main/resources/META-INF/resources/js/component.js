var ajaxTimeOut = null;

// The ajax status ("Please Wait", pageFeedback.xhtml): its layer covers the page and swallows clicks, so it comes only when a
// request runs longer than AJAX_BLOCK_DELAY. Shown at once, it took the click of a button pressed right after typing in a
// field: pressing the button blurs the field, the field's change request starts, the layer appears, and the release of the
// mouse lands on the layer instead of the button. A short request now never blocks; a long one still stops double clicks.
var AJAX_BLOCK_DELAY = 500;
function showAjax() {
	var el = document.getElementById("myAjax");
	if (el === null || ajaxTimeOut !== null) {
		return; // a request already waits for the layer
	}
	ajaxTimeOut = window.setTimeout(function () {
		el.classList.add("ajax-show");
		let cont = document.getElementById("ajaxContent");
		if (cont !== null) {
			cont.style.opacity = 1;
		}
		$('.ui-dialog').css('opacity', '0.95');
	}, AJAX_BLOCK_DELAY);
}
function hideAjax() {
	if (ajaxTimeOut !== null) {
		window.clearTimeout(ajaxTimeOut);
		ajaxTimeOut = null;
	}
	var el = document.getElementById("myAjax");
	if (el !== null) {
		el.classList.remove("ajax-show");
		$('.ui-dialog').css('opacity', '1');
		let cont = document.getElementById("ajaxContent");
		if (cont !== null) {
			cont.style.opacity = 0;
		}
	}
}


function setPageClass(name) {
	document.body.classList.add(name);
}

// The page grid (.colibri_container, commonBody.xhtml) carries "centerOpen" and "rightOpen" while its center and
// right column show a panel, so a page's CSS can share the width between them (default.css, pages with panelMode
// "fixed fluid"). Panels open and close through PrimeFaces' show()/close(), which only change their display, hence
// the observer. "leftPinned" (toggleLeftColumn) keeps a left column that the page collapses for the panels; it ends
// when the right panel closes. "rightDetailOpen" marks a right column that shows a panel of class "detailEditor" (the
// dynamic element and attribute editors) instead of the page's usual one; the View editor collapses its center column
// for them, and "centerPinned" (toggleCenterColumn) brings it back until the detail editor closes. "drillOpen" marks
// a center column that shows the View's drill-through panel. An ajax update that
// renders the grid again (the dashboard's detail edit of a View renders bodyContent) gets a new container, watched
// after the request.
function watchPanelColumns() {
	var container = document.querySelector(".colibri_container");
	if (!container || container.colibriPanelWatch) {
		return;
	}
	container.colibriPanelWatch = true;
	var watch = function (column, name, onClose, panelSelector) {
		var element = container.querySelector(":scope > " + column);
		if (!element) {
			return;
		}
		var update = function () {
			var open = Array.prototype.some.call(element.querySelectorAll(panelSelector || ".ui-panel"), function (panel) {
				return panel.getClientRects().length > 0;
			});
			if (container.classList.contains(name) !== open) {
				container.classList.toggle(name, open);
				if (!open && onClose) {
					onClose();
				}
			}
		};
		new MutationObserver(update).observe(element, { subtree: true, childList: true, attributes: true, attributeFilter: ["style", "class"] });
		update();
	};
	watch(".colibri_center", "centerOpen");
	watch(".colibri_right", "rightOpen", function () {
		container.classList.remove("leftPinned");
	});
	watch(".colibri_right", "rightDetailOpen", function () {
		container.classList.remove("centerPinned");
	}, ".ui-panel.detailEditor");
	watch(".colibri_center", "drillOpen", null, ".ui-panel.drillPanel");
	// brought back over a detail editor, the center column steps aside again once an element or attribute is opened
	// from its lists (a row or a create button): the request shows it in the detail editor
	container.addEventListener("click", function (event) {
		if (container.classList.contains("centerPinned") && event.target.closest(".colibri_center .moduleList tbody tr:not(.ui-datatable-empty-message),.colibri_center button[title^='create']") && window.jQuery) {
			jQuery(document).one("pfAjaxComplete", function () {
				container.classList.remove("centerPinned");
			});
		}
	});
}
document.addEventListener("DOMContentLoaded", function () {
	watchPanelColumns();
	if (window.jQuery) {
		jQuery(document).on("pfAjaxComplete", watchPanelColumns);
	}
});

function toggleLeftColumn() {
	var container = document.querySelector(".colibri_container");
	if (container) {
		container.classList.toggle("leftPinned");
	}
}

function toggleCenterColumn() {
	var container = document.querySelector(".colibri_container");
	if (container) {
		container.classList.toggle("centerPinned");
	}
}

// Whether a confirmation (the global p:confirmPopup of pageFeedback.xhtml) is open. A p:poll that re-renders buttons with
// a p:confirm skips its run meanwhile (onstart="return !confirmOpen();"), so the popup keeps the button it answers for.
function confirmOpen() {
	return $(".ui-confirm-popup:visible, .ui-confirm-dialog:visible").length > 0;
}

// Ask before leaving a page with unsaved changes. The page says so with an element of class
// "unsavedGuard unsaved" (unsavedGuard.xhtml), which every ajax response renders again.
var unsavedGuardSkipUntil = 0;

// A file download submits the form without leaving the page; call this in its onclick.
function skipUnsavedGuard() {
	unsavedGuardSkipUntil = Date.now() + 2000;
}

window.addEventListener("beforeunload", function (event) {
	if (Date.now() < unsavedGuardSkipUntil) {
		return;
	}
	if (document.querySelector(".unsavedGuard.unsaved")) {
		event.preventDefault();
		event.returnValue = true;
	}
});

// The bar with Undo after a save or delete (undoBar.xhtml), also run by the undo button of the editors and the recent
// changes. The bar goes after data-remaining milliseconds, but not while the pointer or the focus is on it.
var undoBar = {
	timer: null,
	at: null,
	edited: false, // a field of the settings was changed since the last save; the server knows only of changes it got
	show: function () {
		var bar = document.querySelector(".undoBar");
		clearTimeout(undoBar.timer);
		if (!bar) {
			return;
		}
		if (bar.dataset.at !== undoBar.at) { // not the same bar rendered again by another request
			undoBar.at = bar.dataset.at;
			undoBar.edited = false;
		}
		var go = function () {
			undoBar.timer = setTimeout(undoBar.close, Math.max(Number(bar.dataset.remaining), 2000));
		};
		var hold = function () {
			clearTimeout(undoBar.timer);
		};
		bar.addEventListener("mouseenter", hold);
		bar.addEventListener("focusin", hold);
		bar.addEventListener("mouseleave", go);
		bar.addEventListener("focusout", go);
		go();
	},
	close: function () {
		clearTimeout(undoBar.timer);
		var bar = document.querySelector(".undoBar");
		if (bar) {
			bar.remove();
			undoBarClose();
		}
	},
	// Undo, or redo, of a change; asks first when the page has changes that are not saved: it is loaded again afterwards.
	run: function (button, change, redo) {
		var parameters = [{ name: "change", value: Number(change) }, { name: "redo", value: redo === true }];
		if (!undoBar.edited && !document.querySelector(".unsavedGuard.unsaved, .editorUndo.unsaved")) {
			undoBarRun(parameters);
			return;
		}
		// after "Yes" the popup clicks its source, having removed jQuery's handlers: an element of its own over the button
		$(".undoBarQuestion").remove();
		var place = button.getBoundingClientRect();
		var source = $("<span class='undoBarQuestion' data-pfconfirmcommand='click'></span>").css({ left: place.left, top: place.top, width: place.width, height: place.height })
			.appendTo(document.body)[0];
		source.addEventListener("click", function () { undoBarRun(parameters); });
		PrimeFaces.confirm({
			source: source,
			type: "popup",
			message: button.dataset.question || (redo ? "Redo this change? Your unsaved changes are lost." : "Undo this change? Your unsaved changes are lost.")
		});
	},
	reload: function () {
		unsavedGuardSkipUntil = Date.now() + 5000;
		window.location.reload();
	}
};
document.addEventListener("change", function (event) {
	if (event.target.closest("form#settingsEditor") && !/filter/i.test(event.target.id)) {
		undoBar.edited = true;
	}
}, true);

// A link that leaves the page (a list row's link to its editor, p:link) is followed once: further clicks on links
// within NAVIGATION_GUARD_MS are ignored, so a double click doesn't load the next page twice in parallel (two renders
// of the same editor at once, resource/doc-internal/fixes/user-rewrite-and-editor-race.md). The ajax status layer did
// this by accident until it got its delay (AJAX_BLOCK_DELAY). The listener runs in the capture phase, so a blocked
// click also never reaches the row (no second rowSelect request). Not guarded: clicks with a modifier key or another
// button (new tab or window), links with a target other than _self or with download, and "#"/javascript: links
// (ajax command links); a click whose default some handler prevents (the link didn't leave the page) sets nothing.
var NAVIGATION_GUARD_MS = 1000;
var navigationStartedAt = 0;

function leavesPage(event) {
	if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
		return false;
	}
	var link = event.target.closest ? event.target.closest("a[href]") : null;
	if (link === null || link.hasAttribute("download")) {
		return false;
	}
	var target = link.getAttribute("target");
	if (target && target !== "_self") {
		return false;
	}
	var href = link.getAttribute("href").trim().toLowerCase();
	return href !== "" && href.charAt(0) !== "#" && href.indexOf("javascript:") !== 0;
}

document.addEventListener("click", function (event) {
	if (!leavesPage(event)) {
		return;
	}
	if (Date.now() - navigationStartedAt < NAVIGATION_GUARD_MS) {
		event.preventDefault();
		event.stopImmediatePropagation();
		return;
	}
	navigationStartedAt = Date.now();
	window.setTimeout(function () {
		if (event.defaultPrevented) {
			navigationStartedAt = 0; // a handler kept the page: the next click counts again
		}
	}, 0);
}, true);

//hide ajax wait triggered from simple links on back button; a page from the back/forward cache takes clicks again
window.addEventListener("pageshow", function () {
	hideAjax();
	navigationStartedAt = 0;
});


function handleMessage(message) {
	var textareaElement = document.getElementById("logPanel:logDisplay");
	if (textareaElement != null) {
		textareaElement.value += message;
		textareaElement.scrollTop = textareaElement.scrollHeight;
	}
}
function clearMessages() {
	var textareaElement = document.getElementById("logPanel:logDisplay");
	if (textareaElement != null) {
		textareaElement.value = "";
	}
}

function scrollLogs() {
	var textareaElement = document.getElementById("logPanel:logDisplay");
	if (textareaElement != null) {
		textareaElement.scrollTop = textareaElement.scrollHeight;
	}
}

function scrollDataTableRows(widgetVar, index) {
	var widget = PF(widgetVar);
	if (!widget) {
		return;
	}
	setTimeout(function () {
		var row = widget.jq.find('[data-ri=' + index + ']')[0];
		if (row) {
			row.scrollIntoView({ block: "center" });
		}
	}, 100);
}

/*
 * onstart of a fitted OLAP table's colResize (viewTable.xhtml, fitWidth): adds every column's shown width as
 * "<table id>_columnWidths" = "id:px,id:px" (the id from the header cell's class colKeyId-<id>), which
 * LayoutEditor.applyShownColumnWidths stores. In resizeMode "fit" the dragged column's neighbour changes too, and
 * PrimeFaces only sends the dragged one. Spanning header cells are left out; a column shown in several header rows
 * counts once.
 */
function colibriColumnWidths(cfg) {
	var tableId = typeof cfg.source === "string" ? cfg.source : (cfg.source && cfg.source.id);
	var table = tableId ? document.getElementById(tableId) : null;
	if (!table) {
		return;
	}
	var header = table.querySelector(".ui-datatable-scrollable-header") || table;
	var widths = {};
	header.querySelectorAll("thead th").forEach(function (th) {
		if (th.colSpan > 1 || th.offsetParent === null) {
			return;
		}
		var match = /(?:^|\s)colKeyId-(\d+)(?:\s|$)/.exec(th.className);
		if (match && !(match[1] in widths)) {
			widths[match[1]] = th.getBoundingClientRect().width.toFixed(1);
		}
	});
	var value = Object.keys(widths).map(function (id) { return id + ":" + widths[id]; }).join(",");
	if (value) {
		cfg.params = (cfg.params || []).concat([{ name: tableId + "_columnWidths", value: value }]);
	}
}

function selectFilterEditRowFromControl(control) {
	var table = PF('filterEdit');
	if (!table) {
		return true;
	}
	var row = $(control).closest('tr.ui-widget-content');
	if (row.length) {
		table.selectRow(row, false);
	}
	return true;
}

function autoCompleteSnapshotValid(widgetVar) {
	var widget = PF(widgetVar);
	if (!widget || !widget.input || !widget.hinput) { return; }
	widget.input.data('validLabel', widget.input.val());
	widget.input.data('validValue', widget.hinput.val());
}

function autoCompleteSetupRestore(widgetVar) {
	var widget = PF(widgetVar);
	if (!widget || widget._restorePatched) { return; }
	widget._restorePatched = true;
	var origIsValid = widget.isValid.bind(widget);
	widget.isValid = function (value, shouldFireClearEvent) {
		// After a restore the browser fires a change event which calls isValid again
		// with the restored label. That label is not in currentItems (the search
		// results), so origIsValid would clear the input a second time, causing a
		// visible flicker. Suppress that redundant call.
		if (widget._suppressNextIsValid) {
			widget._suppressNextIsValid = false;
			return true;
		}
		var valid = origIsValid(value, shouldFireClearEvent);
		if (!valid) {
			var prevLabel = widget.input.data('validLabel');
			var prevValue = widget.input.data('validValue');
			if (prevValue !== undefined && prevValue !== null && prevValue !== '') {
				widget._suppressNextIsValid = true;
				setTimeout(function () { widget._suppressNextIsValid = false; }, 0);
				widget.hinput.val(prevValue);
				widget.input.val(prevLabel);
			}
		}
		return valid;
	};
	// PrimeFaces's setupForceSelection blur handler calls b.trigger("click") on
	// the entire jQuery set of matching items, which fires itemSelect for every
	// suggestion that shares the same label. Replace the handler so only the
	// first matching item is selected.
	widget.input.off('blur').on('blur', function (evt) {
		var focusLeft = null == evt.relatedTarget ||
			PrimeFaces.escapeClientId(evt.relatedTarget.id) !== widget.panelId;
		var currentVal = $(this).val();
		var valid = widget.isValid(currentVal, focusLeft);
		if (widget.cfg.autoSelection && valid && widget.checkMatchedItem &&
			widget.items && !widget.isTabPressed && !widget.itemSelectedWithEnter && focusLeft) {
			var matched = widget.items.filter('[data-item-label="' + CSS.escape(currentVal) + '"]');
			if (matched.length) {
				matched.first().trigger('click');
			}
		}
		widget.checkMatchedItem = false;
	});
}

/**
 * After a selection the re-rendered input keeps the focus with the caret at the end, so a label longer than
 * the control shows its end. Giving up the focus shows its start again (CSS: with an ellipsis).
 */
function autoCompleteShowLabelStart(widgetVar) {
	var widget = PF(widgetVar);
	if (!widget || !widget.input || !widget.input.length) { return; }
	var input = widget.input[0];
	// deferred: PrimeFaces restores focus and caret of the re-rendered input after the request's oncomplete
	setTimeout(function () {
		if (document.activeElement === input) {
			input.blur();
		}
		input.setSelectionRange(0, 0);
		input.scrollLeft = 0;
	}, 0);
}

// a truncated label in full as the control's native tooltip (only while it is truncated)
document.addEventListener('mouseover', function (evt) {
	var input = evt.target;
	if (input && input.matches && input.matches('.analytics-common-filter-input input[type="text"]')) {
		input.title = input !== document.activeElement && input.scrollWidth > input.clientWidth ? input.value : '';
	}
});

function colibriHasValidationErrors(target) {
	if (!target) {
		return false;
	}

	var root = document.getElementById(target);
	if (!root && target.charAt(0) === '#') {
		root = document.querySelector(target);
	}
	if (!root) {
		return false;
	}

	// 1. Find all elements matching the error selectors
	const errorElements = root.querySelectorAll(
		'.ui-state-error, .ui-message-error, .ui-messages-error, .ui-message-fatal, [aria-invalid="true"]'
	);

	// 2. Filter to only visible errors (ignore validation in hidden components)
	const visibleErrors = Array.from(errorElements).filter(el => {
		// Check if element or any parent has display:none
		let current = el;
		while (current && current !== root) {
			const style = window.getComputedStyle(current);
			if (style.display === 'none' || style.visibility === 'hidden') {
				return false; // Element is hidden, skip it
			}
			current = current.parentElement;
		}
		return true; // Element is visible
	});

	// 3. If any visible errors are found, log them to the console
	if (visibleErrors.length > 0) {
		console.warn('Validation failed due to the following elements:', visibleErrors);
	}

	// 4. Return true only if visible errors exist
	return visibleErrors.length > 0;

}

function colibriHideOverlayOnValidationSuccess(widgetVar, target) {
	if (!colibriHasValidationErrors(target)) {
		PF(widgetVar).hide();
	}
}

function captureDropRoles(widgetVar) {
	var tbody = PF(widgetVar).tbody[0];
	var rows = tbody.querySelectorAll('tr');
	var roleTuples = [];
	var currentRole = null;
	for (var i = 0; i < rows.length; i++) {
		var row = rows[i];
		if (row.classList.contains('ui-rowgroup-header')) {
			var roleEl = row.querySelector('.role-label');
			currentRole = roleEl ? roleEl.textContent.trim() : currentRole;
		} else {
			var idEl = row.querySelector('.dimensionid');
			var id = idEl ? idEl.textContent.trim() : '';
			roleTuples.push({ id: id, role: currentRole });
		}
	}
	document.getElementById('settingsPanel:dimensionDropRoles').value = JSON.stringify(roleTuples);
}

// onDrop of the dashboard's p:droppable (analyticsChartTree.xhtml): PrimeFaces passes jQuery UI's drop event, whose
// target is the droppable View block.
function handleChartPanelDrop(event, ui) {
	var target = $(event.target);
	var targetMiddle = target.offset().top + target.outerHeight() / 2;
	var dropPosition = ui.offset.top < targetMiddle ? 'above' : 'below';
	var sourceViewId = ui.draggable.find('.chart-view-id').first().text();
	var targetViewId = target.find('.chart-view-id').first().text();
	onChartPanelDrop([
		{ name: 'sourceViewId', value: sourceViewId },
		{ name: 'targetViewId', value: targetViewId },
		{ name: 'dropPosition', value: dropPosition }
	]);
}

// dimensionConfig.xhtml: a row drag must not also select the row. The flag is set when the drag starts (sortstart),
// before rowSelect may be queued, and rowSelect's onstart skips the request while it is set. Dropping a row where it
// was fires no rowReorder (whose oncomplete clears the flag), so sortstop clears it too, after PrimeFaces' handler.
document.addEventListener('DOMContentLoaded', function () {
	if (!window.jQuery) {
		return;
	}
	$(document).on('sortstart', '.dimensionConfig tbody', function () {
		window.__dimensionsReordering = true;
	});
	$(document).on('sortstop', '.dimensionConfig tbody', function () {
		setTimeout(function () {
			window.__dimensionsReordering = false;
		}, 0);
	});
});

function syncDedicatedDynamicFooter(widgetVarId) {
	var tableWidget = PF(widgetVarId);
	if (!tableWidget) return;

	// Isolate active columns in the header layout block
	var $headerBlock = tableWidget.jq.find('.ui-datatable-scrollable-header:not(.ui-datatable-scrollable-theadclone)');
	var $footerBlock = tableWidget.jq.find('.ui-datatable-scrollable-footer');

	// Select all header TH components containing your unique dynamic class signature
	$headerBlock.find('th[class*="colKeyId-"]').each(function () {
		var $headerCell = $(this);

		// Extract the unique 'colKeyId-XXXX' class string name
		var classMatch = $headerCell.attr('class').match(/colKeyId-\S+/);
		if (classMatch) {
			var targetClass = classMatch[0];
			var targetWidth = $headerCell.outerWidth() - 1;

			// Locate the corresponding TD element in the footer block sharing that exact class token
			$footerBlock.find('td.' + targetClass).css({
				'width': targetWidth + 'px',
				'box-sizing': 'border-box' // Enforces bounds tracking padding adjustments
			});
		}
	});
}

function colibriRedirectToReauth() {
	if (window._colibriAuthRedirectInProgress) {
		return;
	}

	window._colibriAuthRedirectInProgress = true;
	window.location.assign(window.location.href);
}

function colibriNavigateToPreviousPage() {
	if (window.history.length > 1) {
		window.history.back();
		return false;
	}

	if (document.referrer && document.referrer !== window.location.href) {
		window.location.assign(document.referrer);
		return false;
	}

	window.location.assign('/');
	return false;
}

function colibriLooksLikeLoginHtml(responseText) {
	return responseText.indexOf('id="kc-login"') !== -1
		|| responseText.indexOf('kc-form-login') !== -1
		|| responseText.indexOf('/protocol/openid-connect/auth') !== -1;
}

// An ajax request whose session has ended: Quarkus answers it with 499 (quarkus.oidc.authentication.
// java-script-auto-redirect=false: no redirect to Keycloak, which an XHR cannot follow), a bearer request with 401.
// A login page or another HTML page in place of the partial response means the same. The page is loaded again,
// which goes through the login.
function colibriHandleAjaxAuthError(xhr, statusText) {
	var status = xhr && typeof xhr.status === 'number' ? xhr.status : -1;
	var responseText = xhr && typeof xhr.responseText === 'string' ? xhr.responseText : '';
	if (status === 499 || status === 401 || colibriLooksLikeLoginHtml(responseText)
		|| (statusText === 'parsererror' && responseText.indexOf('<partial-response') === -1 && responseText.indexOf('<!DOCTYPE') !== -1)) {
		colibriRedirectToReauth();
	}
}

// Every PrimeFaces ajax request goes through PrimeFaces.ajax.Request.send; its cfg.onerror gets the failed XHR.
// (MyFaces 4 has no "jsf" global, and PrimeFaces sends with global: false, so jQuery's ajaxError never fires.)
document.addEventListener('DOMContentLoaded', function () {
	if (!window.PrimeFaces || !PrimeFaces.ajax || !PrimeFaces.ajax.Request) {
		return;
	}
	var originalSend = PrimeFaces.ajax.Request.send;
	PrimeFaces.ajax.Request.send = function (cfg) {
		var originalOnError = cfg.onerror;
		cfg.onerror = function (xhr, statusText) {
			colibriHandleAjaxAuthError(xhr, statusText);
			if (typeof originalOnError === 'function') {
				return originalOnError.apply(this, arguments);
			}
		};
		return originalSend.apply(this, arguments);
	};
});

// A tag chip in a list: puts the tag into the list's search field (the search covers the Tags column).
function tagSearch(widgetVar, chip) {
	var filter = PrimeFaces.widgets[widgetVar];
	if (filter) {
		filter.jq.val(chip.textContent.trim());
		filter.jq.trigger('keyup');
	}
}

// A list opened with ?search=... (a tag of the home page's tag cloud): the word goes into the list's search field,
// as if typed.
window.addEventListener("load", function () {
	var word = new URLSearchParams(window.location.search).get("search");
	var input = word ? document.querySelector("input[id$=':globalFilter']") : null;
	if (input) {
		$(input).val(word).trigger('keyup');
	}
});

// An unexpected exception of an ajax request (p:ajaxExceptionHandler, pageFeedback.xhtml): a growl instead of the error
// page, so the page and an open editor stay. The exception's text only where the error page shows details too (dev, test).
function colibriAjaxFailed(type, message, showDetails) {
	var notAuthorized = type && type.indexOf("UnauthorizedException") >= 0;
	var text = notAuthorized ? "You are not authorized to do this." : "Something went wrong; what is shown may be incomplete. The details are in the server log.";
	if (typeof hideAjax === "function") {
		hideAjax();
	}
	var growl = window.PF && PF("growlComponent");
	if (growl) {
		growl.renderMessage({ summary: text + (showDetails && message ? " (" + type + ": " + message + ")" : ""), severity: "error" });
	} else {
		alert(text);
	}
}

