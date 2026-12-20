import Foundation

enum ImportScripts {
    /// 注入到每个页面/iframe（documentStart）：拦截 XHR 与 fetch，
    /// 把疑似课表的接口响应通过 messageHandler 交给 App。账号密码不经过这里。
    static let hook = #"""
    (function () {
      if (window.__nwafuHooked) return;
      window.__nwafuHooked = true;
      var KEYS = /KCM|kcmc|KCMC|kbList|xskcb|kcb|courseName|SKXQ|xqj/;
      function keep(url, text) {
        try {
          if (typeof text !== 'string' || text.length < 20 || text.length > 3000000) return;
          if (!KEYS.test(text)) return;
          window.webkit.messageHandlers.nwafuCapture.postMessage({ url: String(url || location.href), body: text });
        } catch (e) {}
      }
      try {
        var oOpen = XMLHttpRequest.prototype.open, oSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function (m, u) { this.__nwafuUrl = u; return oOpen.apply(this, arguments); };
        XMLHttpRequest.prototype.send = function () {
          var x = this;
          x.addEventListener('load', function () {
            try {
              if (x.responseType === '' || x.responseType === 'text') keep(x.__nwafuUrl, x.responseText);
              else if (x.responseType === 'json') keep(x.__nwafuUrl, JSON.stringify(x.response));
            } catch (e) {}
          });
          return oSend.apply(this, arguments);
        };
      } catch (e) {}
      try {
        if (window.fetch) {
          var oFetch = window.fetch;
          window.fetch = function () {
            var args = arguments;
            return oFetch.apply(this, args).then(function (r) {
              try {
                var u = (args[0] && args[0].url) ? args[0].url : args[0];
                r.clone().text().then(function (t) { keep(u, t); }).catch(function () {});
              } catch (e) {}
              return r;
            });
          };
        }
      } catch (e) {}
    })();
    """#

    /// 点击「导入」时执行：解析页面（含同源 iframe）里的课表表格，处理 rowspan/colspan。
    static let collect = #"""
    (function () {
      function txt(el) { return (el.innerText || el.textContent || '').replace(/\u00a0/g, ' ').trim(); }
      function cellsFromDoc(doc) {
        var out = [];
        var tables = doc.querySelectorAll('table');
        for (var ti = 0; ti < tables.length; ti++) {
          var rows = tables[ti].rows;
          if (!rows || rows.length < 3) continue;
          var grid = [];
          for (var r = 0; r < rows.length; r++) {
            if (!grid[r]) grid[r] = [];
            var c = 0, cells = rows[r].cells;
            for (var i = 0; i < cells.length; i++) {
              while (grid[r][c]) c++;
              var cell = cells[i];
              var rs = Math.max(1, cell.rowSpan || 1), cs = Math.max(1, cell.colSpan || 1);
              var info = { el: cell, r: r, c: c, rs: rs, cs: cs };
              for (var a = 0; a < rs; a++) {
                if (!grid[r + a]) grid[r + a] = [];
                for (var b = 0; b < cs; b++) grid[r + a][c + b] = (a === 0 && b === 0) ? info : { ref: info };
              }
              c += cs;
            }
          }
          var dayNames = '一二三四五六日';
          var dayCol = {}, headerRow = -1;
          for (var hr = 0; hr < Math.min(4, grid.length) && headerRow < 0; hr++) {
            var map = {}, found = 0;
            for (var ci = 0; ci < grid[hr].length; ci++) {
              var g = grid[hr][ci];
              if (!g || g.ref) continue;
              var m = txt(g.el).replace(/\s/g, '').match(/(星期|周|礼拜)([一二三四五六日天])/);
              if (m) {
                var d = dayNames.indexOf(m[2] === '天' ? '日' : m[2]) + 1;
                for (var b2 = 0; b2 < g.cs; b2++) map[ci + b2] = d;
                found++;
              }
            }
            if (found >= 5) { dayCol = map; headerRow = hr; }
          }
          if (headerRow < 0) continue;
          var rowSec = {}, last = 0;
          for (var r2 = headerRow + 1; r2 < grid.length; r2++) {
            var sec = null, row = grid[r2] || [];
            for (var c2 = 0; c2 < row.length; c2++) {
              if (dayCol[c2]) continue;
              var g2 = row[c2];
              if (!g2 || g2.ref) continue;
              var s = txt(g2.el).replace(/\d{1,2}:\d{2}/g, '').replace(/\s/g, '');
              var m2 = s.match(/(\d{1,2})[-~—–至](\d{1,2})/);
              if (m2) sec = { s: +m2[1], e: +m2[2] };
              else {
                var m1 = s.match(/^第?(\d{1,2})节?$/) || s.match(/第(\d{1,2})节/);
                if (m1) sec = { s: +m1[1], e: +m1[1] };
              }
            }
            if (!sec) sec = { s: last + 1, e: last + 1 };
            rowSec[r2] = sec; last = sec.e;
          }
          for (var r3 = headerRow + 1; r3 < grid.length; r3++) {
            for (var key in dayCol) {
              var col = +key;
              var g3 = (grid[r3] || [])[col];
              if (!g3 || g3.ref || g3.c !== col) continue;
              var text = txt(g3.el);
              if (!text) continue;
              var endRow = Math.min(grid.length - 1, r3 + g3.rs - 1);
              var sa = rowSec[r3], sb = rowSec[endRow] || sa;
              out.push({ day: dayCol[key], start: sa.s, end: sb.e, text: text });
            }
          }
        }
        return out;
      }
      var all = [];
      function walk(win, depth) {
        try {
          all = all.concat(cellsFromDoc(win.document));
          if (depth < 4) for (var i = 0; i < win.frames.length; i++) walk(win.frames[i], depth + 1);
        } catch (e) {}
      }
      walk(window, 0);
      return JSON.stringify({ url: location.href, cells: all });
    })();
    """#
}
