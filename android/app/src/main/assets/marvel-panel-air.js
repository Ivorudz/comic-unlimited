(function () {
  if (window.top !== window || window.__cuAir) return;
  window.__cuAir = true;
  // Solo en Smart Panel: ahí Marvel tapa con franjas lo que queda afuera de la viñeta (sin franjas = página entera).
  var cut = ' > [data-mask]:not([style*="height: 0px"]):not([style*="width: 0px"])';
  var now = '[data-full-viewport]:has(> [data-testid="masking-overlay"]' + cut + ') [data-testid="image-layer"] ';
  var before = '[data-testid="crossfade-ghost"]:has(> [data-testid="crossfade-ghost-masking-overlay"]' + cut + ') ';
  var css = [now + 'img:not([data-testid="page-low-res"])', now + '[data-testid="page-placeholder"]',
             before + '[data-testid="crossfade-ghost-image"]'].join(',') +
    '{translate:2.5dvw 2.5dvh;scale:.95;transition-property:transform,translate,scale}';
  function apply() {
    var root = document.head || document.documentElement;
    if (!root || document.getElementById('cu-panel-air')) return;
    var s = document.createElement('style');
    s.id = 'cu-panel-air';
    s.textContent = css;
    root.appendChild(s);
  }
  apply();
  setInterval(apply, 1000);
})();
