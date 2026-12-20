(function (cfg) {
  if (window.__cuLogin) { return 'running'; }
  window.__cuLogin = true;
  var host = location.hostname.toLowerCase();
  var canFill = cfg.hosts.some(function (h) { return host === h || host.slice(-(h.length + 1)) === '.' + h; });
  cfg.clickSignIn = /\/viewer\//.test(location.pathname);
  if (!canFill) { cfg.email = ''; cfg.password = ''; }
  var clickedSignIn = false;
  var visible = function (el) { return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length); };
  var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  var fill = function (el, value) {
    el.focus(); setter.call(el, value);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  };
  var attempt = function () {
    var inputs = Array.prototype.slice.call(document.querySelectorAll('input')).filter(visible);
    var pw = inputs.find(function (i) { return i.type === 'password'; });
    var mail = inputs.find(function (i) {
      var t = (i.type || '') + ' ' + (i.name || '') + ' ' + (i.id || '') + ' ' + (i.autocomplete || '') + ' ' + (i.placeholder || '');
      return i.type !== 'password' && i.type !== 'hidden' && /mail|user|login|account/i.test(t);
    });
    if (!pw && !mail) { return false; }
    if (!cfg.email && !cfg.password) { return false; }
    // Sin contraseña, solo después de tocar "Sign In" o en una página de inicio de sesión
    // (nunca, por ejemplo, en un formulario de novedades).
    if (!pw && !clickedSignIn && !/login|log-in|signin|sign-in|auth|account|session/i.test(location.href)) { return false; }
    if (mail && mail.value !== cfg.email) { fill(mail, cfg.email); }
    if (pw && !pw.value) { fill(pw, cfg.password); }
    setTimeout(function () {
      var root = (pw || mail).closest('form') || document;
      var buttons = Array.prototype.slice.call(root.querySelectorAll('button, input[type=submit]')).filter(visible);
      var go = buttons.find(function (b) { return b.type === 'submit'; }) ||
               buttons.find(function (b) { return /^(log ?in|sign ?in|continue|next|continuar|siguiente|iniciar sesi)/i.test((b.innerText || b.value || '').trim()); });
      if (go) { go.click(); }
    }, 500);
    return true;
  };
  // Botones de la bienvenida y de la cuenta de WEBTOON, cada uno una sola vez por página.
  var done = {};
  var textOf = function (b) { return (b.innerText || b.getAttribute('aria-label') || b.value || '').replace(/\s+/g, ' ').trim(); };
  // El "botón" puede ser un <div>: se busca el elemento más chico con ese texto y se toca él (o el botón que lo contiene).
  var press = function (key, pattern) {
    if (done[key]) { return false; }
    var all = Array.prototype.slice.call(document.querySelectorAll('button, a, [role=button], input[type=submit], div, span, li, p')).filter(visible);
    var hits = all.filter(function (b) { return pattern.test(textOf(b)); });
    if (!hits.length) { return false; }
    hits.sort(function (a, b) { return a.getElementsByTagName('*').length - b.getElementsByTagName('*').length; });
    var el = hits[0];
    var target = el.closest('button, a, [role=button], [onclick]') || el;
    done[key] = true;
    ['pointerdown', 'mousedown', 'pointerup', 'mouseup'].forEach(function (t) {
      try { target.dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, view: window })); } catch (e) {}
    });
    target.click();
    return true;
  };
  var clickStep = function () {
    if (press('start', /^get started$/i)) { return true; }
    if (cfg.useGoogle) {
      if (press('google', /^continue with google/i)) { return true; }
    } else if (press('other', /^log ?in with another account$/i)) { clickedSignIn = true; return true; }
    if (cfg.clickSignIn && press('signin', /^(sign ?in|log ?in)$/i)) { clickedSignIn = true; return true; }
    return false;
  };
  if (attempt()) { return 'filled'; }
  clickStep();
  // Los campos y botones pueden aparecer un poco después (o en una ventanita): se reintenta unos segundos.
  var tries = 0;
  var timer = setInterval(function () {
    tries += 1;
    if (attempt() || tries > 57) { clearInterval(timer); return; }
    clickStep();
  }, 700);
  return 'waiting';
})(__CONFIG__);
