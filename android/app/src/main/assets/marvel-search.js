(function (cfg) {
  if (window.top !== window || window.__cuSearch || location.pathname.indexOf('explore') < 0) { return; }
  window.__cuSearch = true;
  var post = function (m) { try { window.cuMarvel.postMessage(JSON.stringify(m)); } catch (e) {} };
  var norm = function (s) {
    return (s || '').toLowerCase().replace(/&/g, ' and ').replace(/[^a-z0-9#]+/g, ' ').replace(/\s+/g, ' ').trim();
  };
  var seriesKey = function (s) {
    return norm(s).replace(/\b(19|20)\d\d\b/g, ' ').replace(/^the /, '').replace(/\s+/g, ' ').trim();
  };
  var target = seriesKey(cfg.series);
  var number = String(cfg.number || '').trim().replace(/^0+(?=\d)/, '').toLowerCase();
  var start = Date.now(), typedAt = 0, tabbed = false;
  // Si la dirección ya trae la búsqueda (/explore?q=…&tab=Issues), no hace falta escribir.
  if (new URLSearchParams(location.search).get('q')) { typedAt = start; tabbed = true; }
  var textOf = function (a) {
    var t = (a.innerText || '') + ' ' + (a.getAttribute('aria-label') || '') + ' ' + (a.title || '');
    a.querySelectorAll('img').forEach(function (i) { t += ' ' + (i.alt || ''); });
    return t.replace(/\s+/g, ' ').trim();
  };
  var typeQuery = function () {
    var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
    var box = inputs.find(function (i) { return /search/i.test(i.placeholder || '') || i.type === 'search'; });
    if (!box) { return false; }
    var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    box.focus(); setter.call(box, cfg.query);
    box.dispatchEvent(new Event('input', { bubbles: true }));
    box.dispatchEvent(new Event('change', { bubbles: true }));
    ['keydown', 'keypress', 'keyup'].forEach(function (type) {
      box.dispatchEvent(new KeyboardEvent(type, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
    });
    var form = box.closest('form');
    if (form && form.requestSubmit) { try { form.requestSubmit(); } catch (e) {} }
    return true;
  };
  var clickIssues = function () {
    var all = Array.prototype.slice.call(document.querySelectorAll('[role=tab], button'));
    var tab = all.find(function (e) { return (e.innerText || '').trim() === 'Issues'; });
    if (tab) { tab.click(); return true; }
    return false;
  };
  var scan = function () {
    var hits = [];
    Array.prototype.slice.call(document.querySelectorAll('a[href*="/issues/"]')).forEach(function (a) {
      var m = (a.getAttribute('href') || '').match(/\/issues\/(\d+)/);
      if (!m) { return; }
      var title = textOf(a), t = norm(title);
      var hash = t.indexOf('#');
      if (hash < 0) { return; }
      var num = t.slice(hash + 1).trim().split(' ')[0].replace(/^0+(?=\d)/, '');
      if (num !== number) { return; }
      if (seriesKey(t.slice(0, hash)) !== target) { return; }
      var y = title.match(/\((\d{4})/);
      hits.push({ id: parseInt(m[1], 10), title: title.slice(0, 120), year: y ? parseInt(y[1], 10) : null });
    });
    if (!hits.length) { return null; }
    if (cfg.year) {
      var ok = hits.filter(function (h) { return h.year === null || h.year <= cfg.year + 1; });
      if (ok.length) {
        ok.sort(function (a, b) { return (b.year || 0) - (a.year || 0); });
        return ok[0];
      }
    }
    return hits[0];
  };
  var timer = setInterval(function () {
    if (!typedAt) { if (typeQuery()) { typedAt = Date.now(); } }
    else if (!tabbed && Date.now() - typedAt > 1500) { tabbed = clickIssues() || Date.now() - typedAt > 5000; }
    // Sin reloj propio: mientras estés en los resultados se sigue mirando (iniciar sesión puede tardar).
    // Quien decide cuándo pasar a "buscalo a mano" es la app. Se deja de mirar a los 5 minutos.
    if (typedAt && Date.now() - typedAt > 800 && location.pathname.indexOf('explore') >= 0) {
      var hit = scan();
      if (hit) { clearInterval(timer); post({ type: 'found', id: hit.id, title: hit.title }); return; }
    }
    if (Date.now() - start > 300000) { clearInterval(timer); }
  }, 600);
})(__CONFIG__);
