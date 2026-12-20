(function () {
  'use strict';
  // Snapshot only the provider's own selectors. Never send provider IDs, URLs or HTML to Android.
  function menu(doc) {
    var snapshot = null;
    function list(root, selector) { return Array.from(root.querySelectorAll(selector)); }
    function label(node) { return String(node.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 100); }
    function marker(node, name) {
      return Array.from(node.classList).some(function (c) { return c === name || c.startsWith(name + '_'); });
    }
    function read() {
      var groups = [];
      function add(root, nodes, hint, select) {
        var entries = nodes.filter(function (node) {
          return !node.disabled && !node.hidden && node.getAttribute('aria-disabled') !== 'true' &&
            !marker(node, 'blocked') && !marker(node, 'disabled') && !node.closest('optgroup[disabled]') &&
            label(node) && !/^(выбрать|выберите|select|оберіть)$/i.test(label(node));
        }).slice(0, 500);
        if (!entries.length || groups.length >= 12) return;
        var sample = hint + ' ' + label(entries[0]);
        var name = /season|сезон/i.test(sample) ? 'Сезон' :
          /episode|сери[яи]|сері[яї]|епізод/i.test(sample) ? 'Серия' :
          /quality|качество|якість|\d{3,4}p/i.test(sample) ? 'Качество' :
          /subtitle|субтитр/i.test(sample) ? 'Субтитры' : 'Озвучка';
        groups.push({root:root, name:name, entries:entries, select:select,
          labels:entries.map(label), current:entries.findIndex(function (n) {
            return n.selected || marker(n, 'active') || marker(n, 'selected') || n.getAttribute('aria-selected') === 'true';
          })});
      }
      list(doc, 'select').forEach(function (el) {
        if (el.disabled || el.multiple || el.closest('form') || el.closest('[hidden]')) return;
        add(el, list(el, 'option'), [el.id, el.name, el.className, el.getAttribute('aria-label')].join(' '), true);
      });
      list(doc, '.select[data-select]').forEach(function (el) {
        add(el, list(el, 'button.select__drop-item'), el.getAttribute('data-select'));
      });
      list(doc, '[class*="dropdown_"]').filter(function (n) { return marker(n, 'dropdown'); }).forEach(function (el) {
        add(el, list(el, '[class*="item_"]').filter(function (item) { return marker(item, 'item'); }), '');
      });
      list(doc, '[class*="seasons_"]').filter(function (n) { return marker(n, 'seasons'); }).forEach(function (el) {
        add(el, list(el, 'button').filter(function (b) { return !b.closest('[class*="episodes_"]'); }), 'season');
        list(el, '[class*="season_"]').filter(function (n) { return marker(n, 'opened'); }).forEach(function (row) {
          add(row, list(row, '[class*="episodes_"] button'), 'episode');
        });
      });
      return groups;
    }
    return function (msg) {
      if (msg.op === 'list') {
        snapshot = {id:msg.id, groups:read()};
        return {id:msg.id, groups:snapshot.groups.map(function (g) {
          return {name:g.name, labels:g.labels, current:g.current};
        })};
      }
      var old = snapshot;
      snapshot = null;
      var failed = {id:msg.id, applied:false};
      if (!old || old.id !== msg.id || msg.op !== 'choose') return failed;
      var g = old.groups[msg.group], fresh = read()[msg.group];
      if (!g || !fresh || g.root !== fresh.root || !g.entries[msg.item] ||
          g.entries[msg.item] !== fresh.entries[msg.item] || g.labels[msg.item] !== fresh.labels[msg.item]) return failed;
      var item = g.entries[msg.item];
      if (fresh.current !== msg.item) {
        if (g.select) {
          g.root.selectedIndex = Array.from(g.root.options).indexOf(item);
          // UA's styled dropdown is separate from the native select.
          var nice = g.root.nextElementSibling;
          if (nice && nice.classList.contains('nice-select')) {
            var current = nice.querySelector('.current');
            if (current) current.textContent = label(item);
            list(nice, '.option').forEach(function (option) {
              option.classList.toggle('selected', option.getAttribute('data-value') === item.value);
            });
          }
          g.root.dispatchEvent(new doc.defaultView.Event('change', {bubbles:true}));
        } else item.click();
      }
      return {id:msg.id, applied:true};
    };
  }
  if (window === window.top) { window.EXSMenu = menu; return; }
  if (window.parent !== window.top) return;
  var handle = menu(document);
  window.addEventListener('message', function (e) {
    if (e.source !== window.parent || e.origin !== 'https://ex-fs.net' || !e.data || !e.data.exsMenu) return;
    var request = e.data.exsMenu;
    if (!Number.isInteger(request.id)) return;
    var result;
    try { result = handle(request); } catch (_) { result = {id:request.id, applied:false}; }
    window.parent.postMessage({exsMenuResult:result}, e.origin);
  });
})();
