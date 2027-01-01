(function () {
    function syncOverflowAxes(body) {
        if (!body) {
            return;
        }

        // Re-check twice because enabling one scrollbar can influence the other axis.
        for (var i = 0; i < 2; i++) {
            var hasVerticalOverflow = body.scrollHeight > (body.clientHeight + 1);
            body.style.overflowY = hasVerticalOverflow ? 'auto' : 'hidden';
            body.classList.toggle('has-overflow-y', hasVerticalOverflow);

            var hasHorizontalOverflow = body.scrollWidth > (body.clientWidth + 1);
            body.style.overflowX = hasHorizontalOverflow ? 'auto' : 'hidden';
            body.classList.toggle('has-overflow-x', hasHorizontalOverflow);
        }
    }

    function applyExternalContentOverflow(root) {
        var scope = root || document;
        var tables = scope.querySelectorAll('.analytics-panel-external-content .viewTable');
        for (var i = 0; i < tables.length; i++) {
            var body = tables[i].querySelector('.ui-datatable-scrollable-body');
            syncOverflowAxes(body);
        }
    }

    function px(value) {
        return parseFloat(value) || 0;
    }

    /**
     * Space the page keeps below an element: per ancestor its bottom margin, the parent's bottom padding and border,
     * and siblings laid out below it (e.g. a footer). Computed from the layout rather than from the document height,
     * which is at least the window height - with short content that would count the empty rest of the window too.
     */
    function trailingSpace(element, stop) {
        var sum = 0;
        for (var e = element; e && e !== stop && e !== document.body && e !== document.documentElement; e = e.parentElement) {
            var style = window.getComputedStyle(e);
            sum += px(style.marginBottom);
            var bottom = e.getBoundingClientRect().bottom;
            for (var s = e.nextElementSibling; s; s = s.nextElementSibling) {
                var siblingStyle = window.getComputedStyle(s);
                if (siblingStyle.position === 'absolute' || siblingStyle.position === 'fixed' || siblingStyle.display === 'none') {
                    continue;
                }
                var rect = s.getBoundingClientRect();
                if (rect.height > 0 && rect.top >= bottom - 1) { // below, not beside (grid/flex columns)
                    sum += rect.height + px(siblingStyle.marginTop) + px(siblingStyle.marginBottom);
                }
            }
            var parent = e.parentElement;
            if (parent) {
                var parentStyle = window.getComputedStyle(parent);
                sum += px(parentStyle.paddingBottom) + px(parentStyle.borderBottomWidth);
            }
        }
        return sum;
    }

    function applyAutoHeight(root) {
        var scope = root || document;
        var tables = scope.querySelectorAll('.analytics-chart-setting-auto-height .viewTable');
        for (var i = 0; i < tables.length; i++) {
            var table = tables[i];
            var body = table.querySelector('.ui-datatable-scrollable-body');
            var wrapper = table.querySelector('.ui-datatable-scrollable-wrapper');
            var scrollable = table.querySelector('.ui-datatable-scrollable-table-wrapper');
            var item = table.closest('.analytics-chart-setting-auto-height');
            if (!body) {
                continue;
            }

            var workspace = table.closest('.analytics-workspace');
            if (!workspace) {
                continue;
            }

            var bodyRect = body.getBoundingClientRect();
            var workspaceRect = workspace.getBoundingClientRect();
            var available;
            var minimum = 120;
            if (window.getComputedStyle(workspace).maxHeight === 'none') {
                // Workspace not capped at the window (portal themes whose page grows and scrolls): the workspace
                // grows with the table, so it can't bound it. Fill to the window bottom instead, measured from the
                // document top (independent of the scroll position), keeping on screen what follows the body inside
                // its widget (sum row, padding) and the page after the widget area (canvas padding, page bottom).
                // A table starting low still gets a third of the window.
                var widgetRect = (item || table).getBoundingClientRect();
                var canvas = table.closest('.analytics-canvas');
                var content = (canvas && canvas.lastElementChild) || item || table;
                var belowBody = Math.max(0, widgetRect.bottom - bodyRect.bottom);
                // summed from styles, inside the workspace as above it: the workspace can be stretched to the page
                // height too (portal theme), so a measured gap below the content held the space a search had freed,
                // and every search or filter change shrank the table further (clearing the search didn't restore it)
                var trailing = trailingSpace(content, workspace) + trailingSpace(workspace);
                available = Math.floor(window.innerHeight - (bodyRect.top + window.scrollY) - belowBody - trailing) - 1; // -1: sub-pixel rounding
                minimum = Math.max(minimum, Math.floor(window.innerHeight / 3));
            } else {
                available = Math.floor(workspaceRect.bottom - bodyRect.top - 12);
            }

            if (available < minimum) {
                available = minimum;
            }

            // content height up to the limit: PrimeFaces (scrollHeight="100%") puts an inline pixel height on the body,
            // derived from the parent - for these auto-height tables that's the table itself, so the body kept its old
            // height when the window grew
            body.style.height = 'auto';
            body.style.maxHeight = available + 'px';
            if (wrapper) {
                //wrapper.style.height = available + 'px';
                wrapper.style.maxHeight = available + 'px';
                wrapper.style.minHeight = '0';
            }
            if (scrollable) {
                scrollable.style.maxHeight = available + 'px';
                scrollable.style.minHeight = '0';
            }
            if (item) {
                item.style.height = 'auto';
                item.style.minHeight = '0';
            }

            syncOverflowAxes(body);
        }
    }

    function scheduleApply(root) {
        window.requestAnimationFrame(function () {
            applyAutoHeight(root);
            applyExternalContentOverflow(root);
        });
    }

    window.refreshAnalyticsAutoTableHeights = function (root) {
        scheduleApply(root);
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', function () {
            scheduleApply(document);
        });
    } else {
        scheduleApply(document);
    }

    window.addEventListener('resize', function () {
        scheduleApply(document);
    });

    if (window.jQuery) {
        window.jQuery(document).on('pfAjaxComplete', function () {
            scheduleApply(document);
        });
    }
})();
