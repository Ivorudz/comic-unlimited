(function () {
  if (window.top !== window || window.__cuZoom) return;
  window.__cuZoom = true;
  var MAX = 5;
  var scale = 1, x = 0, y = 0;   // cuánto se agrandó el dibujo y cuánto se corrió
  var pinch = null, drag = null;
  var taken = false;             // este gesto es nuestro: la página no se entera
  var lastTap = 0, ignoreDouble = 0, told = false;

  function box() {
    var layer = document.querySelector('[data-testid="image-layer"]');
    return layer ? layer.parentElement : null;
  }
  // Solo el dibujo (y lo que tapa las otras viñetas), no las zonas donde se toca para pasar.
  function layers() {
    var b = box(), list = [];
    if (!b) return list;
    for (var i = 0; i < b.children.length; i++) {
      if (b.children[i].querySelector('[data-testid^="click-zone-"]')) break;
      list.push(b.children[i]);
    }
    return list;
  }
  function onDrawing(target) {
    return !!(target && target.closest && location.pathname.indexOf('/viewer') >= 0 &&
      target.closest('[data-testid^="click-zone-"], [data-testid="image-layer"]'));
  }
  function apply(smooth) {
    var b = box();
    if (b) {
      x = Math.min(0, Math.max(b.clientWidth * (1 - scale), x));
      y = Math.min(0, Math.max(b.clientHeight * (1 - scale), y));
    }
    layers().forEach(function (el) {
      el.style.transition = smooth ? 'transform .2s ease-out' : 'none';
      el.style.transformOrigin = '0 0';
      el.style.transform = scale > 1 ? 'translate(' + x + 'px,' + y + 'px) scale(' + scale + ')' : '';
    });
    var on = scale > 1;
    if (on !== told) {
      told = on;
      try { window.webkit.messageHandlers.cuMarvel.postMessage({ type: 'zoom', on: on }); } catch (e) {}
    }
  }
  function reset() {
    if (scale === 1) return;
    scale = 1; x = 0; y = 0; drag = null;
    apply(true);
  }
  function point(t) {
    var b = box(), r = b ? b.getBoundingClientRect() : { left: 0, top: 0 };
    return { x: t.clientX - r.left, y: t.clientY - r.top };
  }
  function startPinch(touches) {
    var a = point(touches[0]), b = point(touches[1]);
    var cx = (a.x + b.x) / 2, cy = (a.y + b.y) / 2;
    pinch = { gap: Math.max(1, Math.hypot(a.x - b.x, a.y - b.y)), scale: scale, px: (cx - x) / scale, py: (cy - y) / scale };
    drag = null;
  }
  function startDrag(touch) {
    var p = point(touch);
    drag = { fromX: p.x, fromY: p.y, x: x, y: y };
  }
  // Un dedo que casi no se movió sigue siendo un toque.
  function slack() { return 8 / ((window.visualViewport && window.visualViewport.scale) || 1); }

  var opts = { capture: true, passive: false };
  window.addEventListener('touchstart', function (e) {
    if (e.touches.length === 1) {
      taken = false; pinch = null;
      drag = null;
      if (scale > 1 && onDrawing(e.target)) startDrag(e.touches[0]);
    } else if (e.touches.length === 2 && onDrawing(e.touches[0].target) && onDrawing(e.touches[1].target)) {
      taken = true;
      startPinch(e.touches);
      if (e.cancelable) e.preventDefault();
    }
  }, opts);
  window.addEventListener('touchmove', function (e) {
    if (pinch && e.touches.length >= 2) {
      var a = point(e.touches[0]), b = point(e.touches[1]);
      scale = Math.min(MAX, Math.max(1, pinch.scale * Math.hypot(a.x - b.x, a.y - b.y) / pinch.gap));
      x = (a.x + b.x) / 2 - pinch.px * scale;
      y = (a.y + b.y) / 2 - pinch.py * scale;
      apply(false);
    } else if (drag && e.touches.length === 1) {
      var p = point(e.touches[0]);
      if (!taken && Math.hypot(p.x - drag.fromX, p.y - drag.fromY) < slack()) return;
      taken = true;
      x = drag.x + p.x - drag.fromX;
      y = drag.y + p.y - drag.fromY;
      apply(false);
    }
    if (taken) {
      if (e.cancelable) e.preventDefault();
      e.stopImmediatePropagation();
    }
  }, opts);
  function ended(e) {
    if (pinch && e.touches.length < 2) {
      pinch = null;
      if (scale < 1.08) reset();
      if (scale > 1 && e.touches.length === 1) startDrag(e.touches[0]);
    }
    if (e.touches.length) return;
    drag = null;
    if (taken) { if (e.cancelable) e.preventDefault(); return; }
    // Agrandado, dos toques seguidos en el medio = volver al tamaño normal.
    if (scale > 1 && e.type === 'touchend' && e.target.closest && e.target.closest('[data-testid="click-zone-center"]')) {
      var now = Date.now();
      if (now - lastTap < 320) { ignoreDouble = now + 600; reset(); lastTap = 0; } else { lastTap = now; }
    }
  }
  window.addEventListener('touchend', ended, opts);
  window.addEventListener('touchcancel', ended, opts);

  // Mover o agrandar con los dedos no cuenta como tocar ni como deslizar para pasar de página.
  ['pointermove', 'pointerup', 'click'].forEach(function (name) {
    window.addEventListener(name, function (e) {
      if (!taken || !e.isTrusted) return;
      e.stopImmediatePropagation();
      if (name === 'click') e.preventDefault();
    }, true);
  });
  window.addEventListener('dblclick', function (e) {
    if (Date.now() < ignoreDouble) { e.stopImmediatePropagation(); e.preventDefault(); }
  }, true);
  ['gesturestart', 'gesturechange', 'gestureend'].forEach(function (name) {
    window.addEventListener(name, function (e) { if (pinch || taken) e.preventDefault(); }, opts);
  });

  // Al pasar de viñeta o de página (tocando los bordes o con nuestros botones) vuelve al tamaño normal.
  window.addEventListener('click', function (e) {
    if (e.target.closest && e.target.closest('[data-testid="click-zone-left"], [data-testid="click-zone-right"]')) reset();
  }, true);
  window.addEventListener('keydown', reset, true);
  window.addEventListener('resize', reset);
})();
