(function (window, document) {
    function showLoadError() {
        var targets = document.querySelectorAll('.analytics-pdfjs-viewer .analytics-pdf-pages');
        for (var i = 0; i < targets.length; i++) {
            targets[i].innerHTML = '<div class="analytics-pdf-error">Failed to load PDF viewer script.</div>';
        }
    }

    function loadScript(src, onDone) {
        if (!src) {
            showLoadError();
            return;
        }
        if (document.querySelector('script[data-analytics-pdf-src="' + src + '"]')) {
            onDone();
            return;
        }
        var script = document.createElement('script');
        script.type = 'text/javascript';
        script.src = src;
        script.async = false;
        script.setAttribute('data-analytics-pdf-src', src);
        script.onload = onDone;
        script.onerror = showLoadError;
        document.head.appendChild(script);
    }

    function bootPdf() {
        var viewer = document.querySelector('.analytics-pdfjs-viewer');
        if (!viewer) {
            return;
        }

        var pdfSrc = viewer.dataset.pdfSrc;
        var rendererSrc = viewer.dataset.rendererSrc;
        var workerSrc = viewer.dataset.workerSrc;

        function initIfReady() {
            window.analyticsPdfWorkerSrc = workerSrc;
            if (window.initAnalyticsPdfJs) {
                window.initAnalyticsPdfJs();
            }
        }

        if (!window.pdfjsLib) {
            loadScript(pdfSrc, function () {
                if (!window.initAnalyticsPdfJs) {
                    loadScript(rendererSrc, initIfReady);
                } else {
                    initIfReady();
                }
            });
        } else if (!window.initAnalyticsPdfJs) {
            loadScript(rendererSrc, initIfReady);
        } else {
            initIfReady();
        }
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', bootPdf);
    } else {
        bootPdf();
    }

    if (window.jQuery) {
        window.jQuery(document).on('pfAjaxComplete', function () {
            bootPdf();
        });
    }
})(window, document);
