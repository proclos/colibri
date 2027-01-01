// PrimeFaces' client window check (core.js, PrimeFaces.clientwindow.assertClientWindowId): a tab keeps its window id (jfwid) in
// sessionStorage and reloads a page that arrives under another id under its own one. A URL without jfwid opened in a tab that already
// has an id (address bar, bookmark) is answered with a redirect to a newly generated id, rendered under it, and then reloaded: the
// page is rendered twice, a dashboard calculates every widget twice. An id the server has just generated for this very request
// (initial redirect, the URL holds it) belongs to no other tab, so the tab takes it over instead of reloading; it starts with that
// window's state (no active project), as a new tab with the same URL does. Every other case stays PrimeFaces' own. Loaded after core.js
// and before the init call (ClientWindowScript).
(function () {
	var clientwindow = window.PrimeFaces && PrimeFaces.clientwindow;
	if (!clientwindow || typeof clientwindow.assertClientWindowId !== 'function') {
		return;
	}
	var assertClientWindowId = clientwindow.assertClientWindowId;
	clientwindow.assertClientWindowId = function () {
		try {
			var urlId = this.getUrlParameter(window.location.href, this.CLIENT_WINDOW_URL_PARAM);
			var tabId = sessionStorage.getItem(this.CLIENT_WINDOW_SESSION_STORAGE);
			if (this.initialRedirect && this.clientWindowId && urlId === this.clientWindowId && tabId !== null && tabId !== urlId) {
				sessionStorage.setItem(this.CLIENT_WINDOW_SESSION_STORAGE, this.clientWindowId);
				return;
			}
		} catch (e) {
			// sessionStorage not available: PrimeFaces' own check decides
		}
		return assertClientWindowId.apply(this, arguments);
	};
})();
