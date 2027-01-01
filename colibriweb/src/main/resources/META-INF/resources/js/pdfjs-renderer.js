(function (window, document) {
    var MIN_ZOOM = 0.5;
    var MAX_ZOOM = 2.5;
    var ZOOM_STEP = 0.1;

    function decodeBase64ToUint8Array(base64) {
        var binary = window.atob((base64 || '').replace(/\s+/g, ''));
        var length = binary.length;
        var bytes = new Uint8Array(length);
        for (var i = 0; i < length; i++) {
            bytes[i] = binary.charCodeAt(i);
        }
        return bytes;
    }

    function setViewerMessage(container, cssClass, message) {
        container.innerHTML = '';
        var msg = document.createElement('div');
        msg.className = cssClass;
        msg.textContent = message;
        container.appendChild(msg);
    }

    function clamp(value, min, max) {
        return Math.max(min, Math.min(max, value));
    }

    function getPdfToolbar(viewer) {
        return viewer.querySelector('.analytics-pdf-toolbar');
    }

    function updateToolbarState(state) {
        if (!state || !state.toolbar) {
            return;
        }
        var pageInput = state.toolbar.querySelector('.analytics-pdf-page-input');
        var pageTotal = state.toolbar.querySelector('.analytics-pdf-page-total');
        var zoomInfo = state.toolbar.querySelector('.analytics-pdf-zoom-info');
        if (pageInput) {
            pageInput.max = String(state.pdfDoc.numPages || 1);
            pageInput.value = String(clamp(state.currentPage || 1, 1, state.pdfDoc.numPages || 1));
        }
        if (pageTotal) {
            pageTotal.textContent = '/ ' + String(state.pdfDoc.numPages || 1);
        }
        if (zoomInfo) {
            zoomInfo.textContent = String(Math.round(state.zoom * 100)) + '%';
        }
    }

    function scrollToPage(state, pageNumber) {
        if (!state || !state.pagesContainer) {
            return;
        }
        var pageIndex = clamp(pageNumber, 1, state.pdfDoc.numPages || 1) - 1;
        var target = state.pagesContainer.querySelectorAll('.analytics-pdf-page-canvas')[pageIndex];
        if (target) {
            target.scrollIntoView({ behavior: 'smooth', block: 'start' });
            state.currentPage = pageIndex + 1;
            updateToolbarState(state);
        }
    }

    function downloadPdf(state) {
        if (!state || !state.base64) {
            return;
        }
        var blob = new Blob([decodeBase64ToUint8Array(state.base64)], { type: 'application/pdf' });
        var blobUrl = URL.createObjectURL(blob);
        var anchor = document.createElement('a');
        anchor.href = blobUrl;
        anchor.download = (state.filename || 'document') + '.pdf';
        document.body.appendChild(anchor);
        anchor.click();
        document.body.removeChild(anchor);
        window.setTimeout(function () {
            URL.revokeObjectURL(blobUrl);
        }, 1000);
    }

    function printPdf(state) {
        if (!state || !state.base64) {
            return;
        }
        var blob = new Blob([decodeBase64ToUint8Array(state.base64)], { type: 'application/pdf' });
        var blobUrl = URL.createObjectURL(blob);
        var printFrame = document.createElement('iframe');
        printFrame.style.position = 'fixed';
        printFrame.style.right = '0';
        printFrame.style.bottom = '0';
        printFrame.style.width = '0';
        printFrame.style.height = '0';
        printFrame.style.border = '0';
        printFrame.src = blobUrl;
        printFrame.onload = function () {
            try {
                if (printFrame.contentWindow) {
                    printFrame.contentWindow.focus();
                    printFrame.contentWindow.print();
                }
            } finally {
                window.setTimeout(function () {
                    URL.revokeObjectURL(blobUrl);
                    if (printFrame.parentNode) {
                        printFrame.parentNode.removeChild(printFrame);
                    }
                }, 1500);
            }
        };
        document.body.appendChild(printFrame);
    }

    function bindToolbarEvents(state) {
        if (!state || !state.toolbar || state.toolbar.dataset.bound === '1') {
            return;
        }
        state.toolbar.dataset.bound = '1';

        state.toolbar.addEventListener('click', function (event) {
            var actionElement = event.target.closest('[data-action]');
            if (!actionElement) {
                return;
            }
            var action = actionElement.getAttribute('data-action');
            if (action === 'zoom-in') {
                state.zoom = clamp(state.zoom + ZOOM_STEP, MIN_ZOOM, MAX_ZOOM);
                renderAllPages(state);
            } else if (action === 'zoom-out') {
                state.zoom = clamp(state.zoom - ZOOM_STEP, MIN_ZOOM, MAX_ZOOM);
                renderAllPages(state);
            } else if (action === 'go-page') {
                var pageInput = state.toolbar.querySelector('.analytics-pdf-page-input');
                if (pageInput) {
                    scrollToPage(state, parseInt(pageInput.value, 10) || 1);
                }
            } else if (action === 'download') {
                downloadPdf(state);
            } else if (action === 'print') {
                printPdf(state);
            }
        });

        var pageInput = state.toolbar.querySelector('.analytics-pdf-page-input');
        if (pageInput) {
            pageInput.addEventListener('keydown', function (event) {
                if (event.key === 'Enter') {
                    event.preventDefault();
                    scrollToPage(state, parseInt(pageInput.value, 10) || 1);
                }
            });
        }

        state.pagesContainer.addEventListener('scroll', function () {
            if (state._scrollUpdatePending) {
                return;
            }
            state._scrollUpdatePending = true;
            window.requestAnimationFrame(function () {
                state._scrollUpdatePending = false;
                var canvases = state.pagesContainer.querySelectorAll('.analytics-pdf-page-canvas');
                if (!canvases.length) {
                    return;
                }
                var containerTop = state.pagesContainer.getBoundingClientRect().top;
                var bestIndex = 0;
                var bestDistance = Number.MAX_VALUE;
                for (var i = 0; i < canvases.length; i++) {
                    var rect = canvases[i].getBoundingClientRect();
                    var distance = Math.abs(rect.top - containerTop);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        bestIndex = i;
                    }
                }
                state.currentPage = bestIndex + 1;
                updateToolbarState(state);
            });
        });
    }

    function renderAllPages(state) {
        state.pagesContainer.innerHTML = '';
        var run = state._renderRun = (state._renderRun || 0) + 1; // a newer run (another zoom click) ends this one

        var sequence = Promise.resolve();
        for (var pageNumber = 1; pageNumber <= state.pdfDoc.numPages; pageNumber++) {
            (function (n) {
                sequence = sequence.then(function () {
                    if (run !== state._renderRun) {
                        return null;
                    }
                    return state.pdfDoc.getPage(n).then(function (page) {
                        if (run !== state._renderRun) {
                            return null;
                        }
                        var unscaledViewport = page.getViewport({ scale: 1 });
                        var containerWidth = state.pagesContainer.clientWidth > 40 ? state.pagesContainer.clientWidth - 16 : unscaledViewport.width;
                        var fitScale = containerWidth / unscaledViewport.width;
                        var viewport = page.getViewport({ scale: fitScale * state.zoom });

                        var canvas = document.createElement('canvas');
                        canvas.className = 'analytics-pdf-page-canvas';
                        canvas.width = Math.ceil(viewport.width);
                        canvas.height = Math.ceil(viewport.height);
                        state.pagesContainer.appendChild(canvas);

                        return page.render({
                            canvasContext: canvas.getContext('2d'),
                            viewport: viewport
                        }).promise;
                    });
                });
            })(pageNumber);
        }

        return sequence.then(function () {
            updateToolbarState(state);
        });
    }

    function renderPdfViewer(viewer) {
        if (!viewer || viewer.dataset.rendered === '1') {
            return;
        }

        var pagesContainer = viewer.querySelector('.analytics-pdf-pages');
        var toolbar = getPdfToolbar(viewer);
        var base64Node = viewer.querySelector('.analytics-pdf-base64');
        var base64 = base64Node ? (base64Node.value || base64Node.textContent || '').trim() : '';

        if (!pagesContainer || !base64) {
            return;
        }

        viewer.dataset.rendered = '1';
        setViewerMessage(pagesContainer, 'analytics-pdf-loading', 'Loading PDF...');

        var bytes;
        try {
            bytes = decodeBase64ToUint8Array(base64);
        } catch (error) {
            viewer.dataset.rendered = '0';
            setViewerMessage(pagesContainer, 'analytics-pdf-error', 'Invalid PDF data.');
            if (window.console && window.console.error) {
                window.console.error('PDF.js base64 decode error', error);
            }
            return;
        }

        function onRenderError(error) {
            viewer.dataset.rendered = '0';
            setViewerMessage(pagesContainer, 'analytics-pdf-error', 'Could not render PDF.');
            if (window.console && window.console.error) {
                window.console.error('PDF.js render error', error);
            }
        }

        function onPdfLoaded(pdf) {
            var state = {
                viewer: viewer,
                toolbar: toolbar,
                pagesContainer: pagesContainer,
                pdfDoc: pdf,
                base64: base64,
                filename: viewer.dataset.pdfFilename,
                zoom: 1,
                currentPage: 1
            };
            viewer._pdfState = state;
            bindToolbarEvents(state);
            return renderAllPages(state);
        }

        var loadingTask;
        try {
            loadingTask = window.pdfjsLib.getDocument({ data: bytes, isEvalSupported: false });
        } catch (error) {
            onRenderError(error);
            return;
        }

        loadingTask.promise.then(onPdfLoaded).catch(function (error) {
            var fallbackTask;
            try {
                fallbackTask = window.pdfjsLib.getDocument({ data: decodeBase64ToUint8Array(base64), disableWorker: true, /* the first try handed its bytes over to the worker */ isEvalSupported: false });
            } catch (fallbackError) {
                onRenderError(error);
                return;
            }
            fallbackTask.promise.then(onPdfLoaded).catch(onRenderError);
        });
    }

    function initAnalyticsPdfJs() {
        if (!window.pdfjsLib) {
            var missingLibViewers = document.querySelectorAll('.analytics-pdfjs-viewer .analytics-pdf-pages');
            for (var m = 0; m < missingLibViewers.length; m++) {
                setViewerMessage(missingLibViewers[m], 'analytics-pdf-error', 'PDF library not loaded.');
            }
            window.setTimeout(initAnalyticsPdfJs, 200);
            return;
        }

        var firstViewer = document.querySelector('.analytics-pdfjs-viewer');
        if (!window.analyticsPdfWorkerSrc && firstViewer && firstViewer.dataset.workerSrc) {
            window.analyticsPdfWorkerSrc = firstViewer.dataset.workerSrc;
        }

        if (!window.__analyticsPdfWorkerConfigured) {
            if (window.analyticsPdfWorkerSrc) {
                window.pdfjsLib.GlobalWorkerOptions.workerSrc = window.analyticsPdfWorkerSrc;
            }
            window.__analyticsPdfWorkerConfigured = true;
        }

        var viewers = document.querySelectorAll('.analytics-pdfjs-viewer');
        for (var i = 0; i < viewers.length; i++) {
            renderPdfViewer(viewers[i]);
        }
    }

    window.initAnalyticsPdfJs = initAnalyticsPdfJs;

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initAnalyticsPdfJs);
    } else {
        initAnalyticsPdfJs();
    }

    window.addEventListener('load', initAnalyticsPdfJs);

    if (window.jQuery) {
        window.jQuery(document).on('pfAjaxComplete', function () {
            initAnalyticsPdfJs();
        });
    }
})(window, document);
