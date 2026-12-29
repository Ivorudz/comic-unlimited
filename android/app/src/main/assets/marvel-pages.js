(function () {
  if (window.top !== window || window.__cuPages) return;
  window.__cuPages = true;
  var last = '', open = '';
  // Los dos números que el lector dice en voz alta para quien no ve la pantalla: "Page 5 of 22".
  function read() {
    var spoken = document.querySelectorAll('[aria-live="polite"]');
    for (var i = 0; i < spoken.length; i++) {
      var m = /Page ([0-9]+) of ([0-9]+)/.exec(spoken[i].textContent || '');
      if (m) return [Number(m[1]), Number(m[2])];
    }
    // Lector vertical: la página que está a la mitad de la pantalla.
    var rows = document.querySelectorAll('[data-page-index]'), page = 1;
    if (!rows.length) return null;
    for (var j = 0; j < rows.length; j++) {
      if (rows[j].getBoundingClientRect().top <= window.innerHeight / 2) page = j + 1;
    }
    return [page, rows.length];
  }
  // La pantalla final, donde ofrece el siguiente: ahí no se puede avanzar más.
  function atEnd() {
    if (document.querySelector('[data-testid="viewer-bottom-bar"] button[aria-label="Next"]:disabled')) return true;
    // Lector vertical: recién cuando ya no se ve la última página (o no se puede bajar más).
    var last = document.querySelector('[data-testid="scroll-viewer-end-view"]');
    var r = last && last.getBoundingClientRect();
    return !!r && (r.top < window.innerHeight * 0.15 || r.bottom <= window.innerHeight + 8);
  }
  function send(m) {
    try {
      if (window.webkit && window.webkit.messageHandlers) window.webkit.messageHandlers.cuMarvel.postMessage(m);
      else window.cuMarvel.postMessage(JSON.stringify(m));
    } catch (e) {}
  }
  setInterval(function () {
    var issue = /[/]viewer[/]([0-9]+)/.exec(location.pathname);
    var p = issue ? read() : null;
    if (!p || !p[1]) return;
    // Solo cuenta si antes se vio este mismo número abierto (al pasar al siguiente, la pantalla final tarda en irse).
    var end = atEnd();
    if (!end) open = issue[1];
    else if (open !== issue[1]) return;
    var key = issue[1] + ':' + p[0] + ':' + p[1] + ':' + end;
    if (key === last) return;
    last = key;
    send({ type: 'page', issue: Number(issue[1]), page: Math.min(p[0], p[1]), total: p[1], end: end });
  }, 400);
})();
