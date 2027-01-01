/**
 * Tracks Ctrl/Meta state and injects it into PrimeFaces ajax requests.
 */

(function () {
    'use strict';

    var modifierKeyState = {
        ctrlKey: false,
        metaKey: false
    };

    function updateModifierState(event) {
        modifierKeyState.ctrlKey = !!event.ctrlKey;
        modifierKeyState.metaKey = !!event.metaKey;
    }

    function resetModifierState() {
        modifierKeyState.ctrlKey = false;
        modifierKeyState.metaKey = false;
    }

    function buildParams() {
        return [
            { name: 'ctrlKeyPressed', value: String(modifierKeyState.ctrlKey) },
            { name: 'metaKeyPressed', value: String(modifierKeyState.metaKey) }
        ];
    }

    function mergeParams(target) {
        if (!target) {
            return;
        }

        if (!Array.isArray(target.params)) {
            target.params = [];
        }

        target.params = target.params.filter(function (param) {
            return param && param.name !== 'ctrlKeyPressed' && param.name !== 'metaKeyPressed';
        }).concat(buildParams());
    }

    // The requests of p:ajax and the command components start with PrimeFaces.ab (LazyOlapTreeModel reads the
    // parameters). Patched once the page has loaded PrimeFaces' core.js; MyFaces 4 has no "jsf" global to patch.
    function patchPrimeFacesAb() {
        if (!window.PrimeFaces || typeof window.PrimeFaces.ab !== 'function') {
            return;
        }
        var originalAb = window.PrimeFaces.ab;
        window.PrimeFaces.ab = function (cfg, ext) {
            mergeParams(cfg);
            mergeParams(ext);
            return originalAb.apply(this, arguments);
        };
    }

    document.addEventListener('keydown', updateModifierState, true);
    document.addEventListener('keyup', updateModifierState, true);
    document.addEventListener('mousedown', updateModifierState, true);
    document.addEventListener('mouseup', updateModifierState, true);
    window.addEventListener('blur', resetModifierState);

    document.addEventListener('DOMContentLoaded', patchPrimeFacesAb);
})();
