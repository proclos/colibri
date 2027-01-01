// The application's Mermaid (/js/mermaid.min.js) is version 12, whose default theme ("redux-color") gives every
// node its own pastel fill as an inline style. Inline styles win over the documentation theme's diagram
// styles, which are made for Mermaid 11: light nodes with the theme's light text in dark mode. The classic
// "default" theme sets no inline colours, so the documentation theme's colours apply in both colour schemes.
(function () {
  if (typeof mermaid === "undefined" || typeof mermaid.initialize !== "function") return;
  var initialize = mermaid.initialize.bind(mermaid);
  mermaid.initialize = function (config) {
    return initialize(Object.assign({}, config, { theme: "default" }));
  };
})();
