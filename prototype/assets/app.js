/* GameBug-Triage 原型交互工具 */
(function () {
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

  function toast(message) {
    let el = document.getElementById('proto-toast');
    if (!el) {
      el = document.createElement('div');
      el.id = 'proto-toast';
      el.className = 'toast';
      document.body.appendChild(el);
    }
    el.innerHTML = '<span class="toast-dot"></span>' + message;
    requestAnimationFrame(() => el.classList.add('show'));
    clearTimeout(window.__protoToastTimer);
    window.__protoToastTimer = setTimeout(() => el.classList.remove('show'), 2400);
  }

  function setLoading(btn, text) {
    if (!btn) return () => {};
    const original = btn.innerHTML;
    btn.classList.add('loading');
    btn.disabled = true;
    if (text) btn.textContent = text;
    return () => {
      btn.classList.remove('loading');
      btn.disabled = false;
      btn.innerHTML = original;
    };
  }

  function ticketNo() {
    const d = new Date();
    const pad = n => String(n).padStart(2, '0');
    const stamp = `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}`;
    const rand = Math.floor(1000 + Math.random() * 9000);
    return `T${stamp}${rand}`;
  }

  function initials(name) {
    return (name || 'P').slice(0, 2).toUpperCase();
  }

  window.Proto = { $, $$, toast, setLoading, ticketNo, initials };
})();
