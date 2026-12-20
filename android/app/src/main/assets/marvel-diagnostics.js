(function () {
  var vis = function (el) { return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length); };
  var texts = Array.prototype.slice.call(document.querySelectorAll('button, a, [role=button]')).filter(vis)
    .map(function (b) { return (b.tagName + ': ' + (b.innerText || b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim()).slice(0, 60); })
    .filter(function (t) { return t.length > 3; }).slice(0, 25);
  var frames = Array.prototype.slice.call(document.querySelectorAll('iframe')).map(function (f) { return f.src || '(sin dirección)'; });
  return JSON.stringify({ direccion: location.href, titulo: document.title, ventanitas: frames, botones: texts }, null, 1);
})();
