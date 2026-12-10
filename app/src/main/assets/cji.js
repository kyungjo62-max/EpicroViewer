// epicro 상태 앱: 원격 화면용 천지인 자판 (다 치고 ↵ 로 PC 에 보내기)
(function () {
  'use strict';

  // ===== 조합 로직 (화면과 무관) =====
  var GROUPS = { g: ['ㄱ', 'ㅋ', 'ㄲ'], n: ['ㄴ', 'ㄹ'], d: ['ㄷ', 'ㅌ', 'ㄸ'], b: ['ㅂ', 'ㅍ', 'ㅃ'], s: ['ㅅ', 'ㅎ', 'ㅆ'], j: ['ㅈ', 'ㅊ', 'ㅉ'], o: ['ㅇ', 'ㅁ'] };
  // 천지인 획(ㅣ · ㅡ) → 모음
  var VOWEL = {
    'ㅣ': 'ㅣ', 'ㅡ': 'ㅡ', 'ㅣ·': 'ㅏ', 'ㅣ··': 'ㅑ', '·ㅣ': 'ㅓ', '··ㅣ': 'ㅕ', '·ㅡ': 'ㅗ', '··ㅡ': 'ㅛ',
    'ㅡ·': 'ㅜ', 'ㅡ··': 'ㅠ', 'ㅡㅣ': 'ㅢ', 'ㅣ·ㅣ': 'ㅐ', 'ㅣ··ㅣ': 'ㅒ', '·ㅣㅣ': 'ㅔ', '··ㅣㅣ': 'ㅖ',
    '·ㅡㅣ': 'ㅚ', '·ㅡㅣ·': 'ㅘ', '·ㅡㅣ·ㅣ': 'ㅙ', 'ㅡ·ㅣ': 'ㅟ', 'ㅡ··ㅣ': 'ㅝ', 'ㅡ··ㅣㅣ': 'ㅞ'
  };
  var PARTIAL = { '·': 'ㆍ', '··': 'ᆢ' }; // 아직 모음이 안 된 점
  var CHO = 'ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ';
  var JUNG = 'ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ';
  var JONG = ['', 'ㄱ', 'ㄲ', 'ㄳ', 'ㄴ', 'ㄵ', 'ㄶ', 'ㄷ', 'ㄹ', 'ㄺ', 'ㄻ', 'ㄼ', 'ㄽ', 'ㄾ', 'ㄿ', 'ㅀ', 'ㅁ', 'ㅂ', 'ㅄ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ'];
  var DBL = { 'ㄱㅅ': 'ㄳ', 'ㄴㅈ': 'ㄵ', 'ㄴㅎ': 'ㄶ', 'ㄹㄱ': 'ㄺ', 'ㄹㅁ': 'ㄻ', 'ㄹㅂ': 'ㄼ', 'ㄹㅅ': 'ㄽ', 'ㄹㅌ': 'ㄾ', 'ㄹㅍ': 'ㄿ', 'ㄹㅎ': 'ㅀ', 'ㅂㅅ': 'ㅄ' };
  var isCons = function (c) { return CHO.indexOf(c) >= 0; };
  var isVowel = function (c) { return JUNG.indexOf(c) >= 0; };
  var canJong = function (c) { return JONG.indexOf(c) > 0; };

  /** 요소(자음 1글자 / 모음 획 문자열 / 그 밖 문자) → 표시 문자열 */
  function render(els) {
    var j = els.map(function (e) {
      if (e.t === 'v') return VOWEL[e.s] || PARTIAL[e.s] || e.s;
      return e.c;
    });
    var out = '', i = 0, n = j.length;
    while (i < n) {
      var c = j[i];
      if (isCons(c) && i + 1 < n && isVowel(j[i + 1])) {
        var L = c, V = j[i + 1], T = '';
        i += 2;
        if (i < n && isCons(j[i]) && canJong(j[i]) && !(i + 1 < n && isVowel(j[i + 1]))) {
          T = j[i]; i++;
          if (i < n && isCons(j[i]) && DBL[T + j[i]] && !(i + 1 < n && isVowel(j[i + 1]))) { T = DBL[T + j[i]]; i++; }
        }
        out += String.fromCharCode(0xAC00 + (CHO.indexOf(L) * 21 + JUNG.indexOf(V)) * 28 + JONG.indexOf(T));
      } else { out += c; i++; }
    }
    return out;
  }

  function Composer() { this.els = []; this.lastGroup = null; this.lastAt = 0; }
  Composer.prototype.cons = function (g, now) {
    var last = this.els[this.els.length - 1], list = GROUPS[g];
    now = now || Date.now();
    if (last && last.t === 'c' && last.g === g && this.lastGroup === g && now - this.lastAt < 1200) {
      last.i = (last.i + 1) % list.length; last.c = list[last.i];
    } else this.els.push({ t: 'c', g: g, i: 0, c: list[0] });
    this.lastGroup = g; this.lastAt = now;
  };
  Composer.prototype.stroke = function (s) {
    var last = this.els[this.els.length - 1];
    if (last && last.t === 'v') {
      var cand = last.s + s;
      if (VOWEL[cand] || PARTIAL[cand]) { last.s = cand; this.lastGroup = null; return; }
    }
    // ㆍ 다음에 바로 이어지지 않는 점은 새 모음으로
    this.els.push({ t: 'v', s: s });
    this.lastGroup = null;
  };
  Composer.prototype.char = function (c) { this.els.push({ t: 'x', c: c }); this.lastGroup = null; };
  Composer.prototype.back = function () {
    var last = this.els[this.els.length - 1];
    if (!last) return false;
    if (last.t === 'v' && last.s.length > 1) last.s = last.s.slice(0, -1); else this.els.pop();
    this.lastGroup = null;
    return true;
  };
  Composer.prototype.text = function () { return render(this.els); };
  Composer.prototype.clear = function () { this.els = []; this.lastGroup = null; };

  // ===== 글자 → 두벌식 키 =====
  var KEY = {
    'ㄱ': 'r', 'ㄲ': 'R', 'ㄴ': 's', 'ㄷ': 'e', 'ㄸ': 'E', 'ㄹ': 'f', 'ㅁ': 'a', 'ㅂ': 'q', 'ㅃ': 'Q', 'ㅅ': 't', 'ㅆ': 'T', 'ㅇ': 'd',
    'ㅈ': 'w', 'ㅉ': 'W', 'ㅊ': 'c', 'ㅋ': 'z', 'ㅌ': 'x', 'ㅍ': 'v', 'ㅎ': 'g',
    'ㅏ': 'k', 'ㅐ': 'o', 'ㅑ': 'i', 'ㅒ': 'O', 'ㅓ': 'j', 'ㅔ': 'p', 'ㅕ': 'u', 'ㅖ': 'P', 'ㅗ': 'h', 'ㅘ': 'hk', 'ㅙ': 'ho', 'ㅚ': 'hl',
    'ㅛ': 'y', 'ㅜ': 'n', 'ㅝ': 'nj', 'ㅞ': 'np', 'ㅟ': 'nl', 'ㅠ': 'b', 'ㅡ': 'm', 'ㅢ': 'ml', 'ㅣ': 'l',
    'ㄳ': 'rt', 'ㄵ': 'sw', 'ㄶ': 'sg', 'ㄺ': 'fr', 'ㄻ': 'fa', 'ㄼ': 'fq', 'ㄽ': 'ft', 'ㄾ': 'fx', 'ㄿ': 'fv', 'ㅀ': 'fg', 'ㅄ': 'qt'
  };
  var SHIFTED = { '!': '1', '@': '2', '#': '3', '$': '4', '%': '5', '^': '6', '&': '7', '*': '8', '(': '9', ')': '0', '_': '-', '+': '=', '{': '[', '}': ']', '|': '\\', ':': ';', '"': "'", '<': ',', '>': '.', '?': '/', '~': '`' };
  var PLAIN = "`1234567890-=[]\\;',./ ";

  /** 문자열 → [{k, shift, ko}] (ko: true 한글 모드 필요 / false 영문 / null 상관없음) */
  function toKeys(str) {
    var out = [];
    var push = function (seq, ko) {
      for (var i = 0; i < seq.length; i++) {
        var ch = seq[i], up = ch >= 'A' && ch <= 'Z';
        out.push({ k: up ? ch.toLowerCase() : ch, shift: up, ko: ko });
      }
    };
    for (var i = 0; i < str.length; i++) {
      var c = str[i], code = c.charCodeAt(0);
      if (code >= 0xAC00 && code <= 0xD7A3) {
        var x = code - 0xAC00, jong = x % 28, jung = ((x - jong) / 28) % 21, cho = Math.floor(x / 588);
        push(KEY[CHO[cho]], true); push(KEY[JUNG[jung]], true); if (jong) push(KEY[JONG[jong]], true);
      } else if (KEY[c]) push(KEY[c], true);
      else if (c === 'ㆍ' || c === 'ᆢ') continue; // 모음이 안 된 점은 보내지 않음
      else if (/[a-z]/.test(c)) out.push({ k: c, shift: false, ko: false });
      else if (/[A-Z]/.test(c)) out.push({ k: c.toLowerCase(), shift: true, ko: false });
      else if (SHIFTED[c]) out.push({ k: SHIFTED[c], shift: true, ko: null });
      else if (PLAIN.indexOf(c) >= 0) out.push({ k: c, shift: false, ko: null });
    }
    return out;
  }

  var core = { Composer: Composer, render: render, toKeys: toKeys };
  if (typeof module !== 'undefined' && module.exports) { module.exports = core; return; }
  if (window.__epCji) return;
  window.__epCji = core;

  // ===== 원격 화면 자판 패널 =====
  var css =
    '.ep-cji{display:flex;flex-direction:column;gap:4px;padding:4px 4px max(4px,env(safe-area-inset-bottom));background:#0b0b0d;user-select:none;-webkit-user-select:none;touch-action:none}' +
    '.ep-cji[hidden]{display:none}' +
    '.ep-pre{display:flex;align-items:center;gap:6px;min-height:40px;padding:0 6px;border-radius:6px;background:#1c1d21;color:#f0eee9;font-size:17px}' +
    '.ep-pre span{flex:1;overflow-x:auto;white-space:nowrap}.ep-pre span:empty::before{content:"입력하고 ↵ 를 누르면 PC 로 보냅니다";color:#77757a;font-size:13px}' +
    '.ep-grid{display:grid;gap:4px}.ep-k{display:flex;align-items:center;justify-content:center;height:46px;border-radius:6px;background:#2a2b30;color:#f0eee9;font-size:19px}' +
    '.ep-k.f{background:#1f2024;color:#c9c7c3;font-size:15px}.ep-k.on{background:#4a4f9a;color:#fff}.ep-k.down{background:#45474f}' +
    'button.ep-btn[aria-pressed="true"]{background:#3b3f7a!important;border-color:#9da5ff!important}' +
    // 가로: 영상은 왼쪽 끝(높이 꽉), 자판은 오른쪽 남는 칸에 겹치지 않게
    '.viewer{--ep-pw:clamp(300px,calc(100vw - 133.34vh),50vw)}' +
    '@media (orientation: landscape) and (max-height: 600px){.viewer.ep-side .viewer-area{margin-right:var(--ep-pw)}' +
    '.ep-cji{position:absolute;right:0;top:0;bottom:0;width:var(--ep-pw);z-index:1;justify-content:flex-end;padding:6px max(6px,env(safe-area-inset-right)) 6px 6px}' +
    '.ep-k{height:40px;font-size:17px}.ep-pre{min-height:36px}}';
  try { var sh = new CSSStyleSheet(); sh.replaceSync(css); document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sh]); }
  catch (e) { try { var st = document.createElement('style'); st.textContent = css; document.head.appendChild(st); } catch (e2) { } }

  var comp = new Composer(), mode = 'ko', shift = false;
  var LAYOUT = {
    ko: [['ㅣ', 'ㆍ', 'ㅡ', '⌫'], ['ㄱㅋ', 'ㄴㄹ', 'ㄷㅌ', '↵'], ['ㅂㅍ', 'ㅅㅎ', 'ㅈㅊ', '.,?!'], ['!#1|한/영', 'ㅇㅁ', '␣', 'Esc']],
    en: [['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'], ['q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p'], ['a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l', '⌫'], ['⇧', 'z', 'x', 'c', 'v', 'b', 'n', 'm', '.', '↵'], ['!#1', '한/영', '␣', 'Esc']],
    sym: [['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'], ['!', '@', '#', '$', '%', '^', '&', '*', '(', ')'], ['-', '_', '=', '+', '/', '?', ':', ';', "'", '"'], [',', '.', '~', '[', ']', '<', '>', '\\', '|', '⌫'], ['한/영', '␣', 'Esc', '↵']]
  };
  var CONS_KEY = { 'ㄱㅋ': 'g', 'ㄴㄹ': 'n', 'ㄷㅌ': 'd', 'ㅂㅍ': 'b', 'ㅅㅎ': 's', 'ㅈㅊ': 'j', 'ㅇㅁ': 'o' };
  var STROKE = { 'ㅣ': 'ㅣ', 'ㆍ': '·', 'ㅡ': 'ㅡ' };
  var punctIdx = 0, punctAt = 0, PUNCT = ['.', ',', '?', '!'];

  var viewer = function () { try { return typeof remoteViewer !== 'undefined' ? remoteViewer : null; } catch (e) { return null; } };
  var toast = function (t) { try { var v = viewer(); if (v && typeof viewerToast === 'function') viewerToast(v, t); } catch (e) { } };
  function sendRaw(msg) { var v = viewer(); if (!v || typeof viewerSend !== 'function') return false; viewerSend(v, msg); return true; }

  // 키를 순서대로 조금씩 띄워 보냄 (PC 입력기가 따라오게)
  var queue = [], busy = false;
  function pump() {
    if (!queue.length) { busy = false; return; }
    busy = true; var m = queue.shift(); sendRaw(m); setTimeout(pump, 12);
  }
  function enqueue(m) { queue.push(m); if (!busy) pump(); }
  function tap(k, withShift) {
    if (withShift) enqueue({ t: 'key', k: 'Shift', down: true });
    enqueue({ t: 'key', k: k, down: true }); enqueue({ t: 'key', k: k, down: false });
    if (withShift) enqueue({ t: 'key', k: 'Shift', down: false });
  }
  function setHangul(on) {
    var v = viewer(); if (!v) return;
    if (!!v.hangul !== on) { enqueue({ t: 'key', k: 'HangulMode' }); v.hangul = on; try { v.kbdBuild && v.kbdBuild(); } catch (e) { } }
  }
  function sendText(text, withEnter) {
    var v = viewer();
    if (!v) return;
    if (!v.control) { toast('PC 가 조작을 허용하지 않아 보낼 수 없습니다.'); return; }
    var keys = toKeys(text);
    for (var i = 0; i < keys.length; i++) {
      if (keys[i].ko !== null) setHangul(keys[i].ko);
      tap(keys[i].k, keys[i].shift);
    }
    if (withEnter) tap('Enter', false);
  }

  var panel, preview, grid;
  function refresh() { if (preview) preview.textContent = comp.text(); }
  function build() {
    grid.innerHTML = '';
    var rows = LAYOUT[mode];
    rows.forEach(function (row) {
      var r = document.createElement('div');
      r.className = 'ep-grid';
      var cols = [];
      row.forEach(function (label) {
        if (label === '!#1|한/영') { cols.push('.5fr .5fr'); return; }
        cols.push(label === '␣' ? (mode === 'ko' ? '1fr' : '3fr') : '1fr');
      });
      r.style.gridTemplateColumns = cols.join(' ');
      row.forEach(function (label) {
        (label === '!#1|한/영' ? ['!#1', '한/영'] : [label]).forEach(function (l) {
          var b = document.createElement('div');
          b.className = 'ep-k' + (/^(⌫|↵|⇧|!#1|한\/영|Esc|␣|\.,\?!)$/.test(l) ? ' f' : '');
          if (l === '⇧' && shift) b.className += ' on';
          b.textContent = l === '␣' ? '' : (mode === 'en' && shift && l.length === 1 && /[a-z]/.test(l) ? l.toUpperCase() : l);
          b.dataset.k = l;
          r.appendChild(b);
        });
      });
      grid.appendChild(r);
    });
  }
  function press(l) {
    var now = Date.now();
    if (l === '↵') { var t = comp.text(); comp.clear(); refresh(); sendText(t, true); return; }
    if (l === '⌫') { if (!comp.back()) tap('Backspace', false); refresh(); return; }
    if (l === 'Esc') { comp.clear(); refresh(); tap('Escape', false); return; }
    if (l === '한/영') { mode = mode === 'ko' ? 'en' : 'ko'; shift = false; build(); return; }
    if (l === '!#1') { mode = mode === 'sym' ? 'ko' : 'sym'; build(); return; }
    if (l === '⇧') { shift = !shift; build(); return; }
    if (l === '␣') { comp.char(' '); refresh(); return; }
    if (l === '.,?!') {
      var last = comp.els[comp.els.length - 1];
      if (last && last.t === 'x' && PUNCT.indexOf(last.c) >= 0 && now - punctAt < 1200) { punctIdx = (punctIdx + 1) % PUNCT.length; last.c = PUNCT[punctIdx]; }
      else { punctIdx = 0; comp.char('.'); }
      punctAt = now; refresh(); return;
    }
    if (mode === 'ko' && CONS_KEY[l]) { comp.cons(CONS_KEY[l], now); refresh(); return; }
    if (mode === 'ko' && STROKE[l]) { comp.stroke(STROKE[l]); refresh(); return; }
    if (l.length === 1) {
      comp.char(mode === 'en' && shift && /[a-z]/.test(l) ? l.toUpperCase() : l);
      if (shift && mode === 'en') { shift = false; build(); }
      refresh();
    }
  }
  function relayout() { try { var v = viewer(); if (v && typeof viewerLayout === 'function') viewerLayout(v); } catch (e) { } }

  function attach(viewerEl) {
    if (viewerEl.querySelector('.ep-cji')) return;
    panel = document.createElement('div'); panel.className = 'ep-cji'; panel.hidden = true;
    var pre = document.createElement('div'); pre.className = 'ep-pre';
    preview = document.createElement('span'); pre.appendChild(preview);
    grid = document.createElement('div'); grid.style.display = 'flex'; grid.style.flexDirection = 'column'; grid.style.gap = '4px';
    panel.appendChild(pre); panel.appendChild(grid);
    viewerEl.appendChild(panel);
    comp.clear(); mode = 'ko'; shift = false; build(); refresh();
    var held = null;
    grid.addEventListener('pointerdown', function (e) {
      var b = e.target.closest('.ep-k'); if (!b) return;
      e.preventDefault(); b.classList.add('down'); held = b;
      try { navigator.vibrate && navigator.vibrate(8); } catch (x) { }
      press(b.dataset.k);
    });
    var up = function () { if (held) { held.classList.remove('down'); held = null; } };
    grid.addEventListener('pointerup', up); grid.addEventListener('pointercancel', up);
    grid.addEventListener('contextmenu', function (e) { e.preventDefault(); });

    // 상단 줄에 [한글] 버튼: 누르면 천지인 패널 열기/닫기 (사이트 자판은 닫음)
    var bar = viewerEl.querySelector('.viewer-bar');
    if (bar && !bar.querySelector('.ep-btn')) {
      var btn = document.createElement('button');
      btn.type = 'button'; btn.className = 'ep-btn'; btn.textContent = '한글'; btn.setAttribute('aria-pressed', 'false');
      var kb = bar.querySelector('.viewer-kb');
      if (kb && kb.nextSibling) bar.insertBefore(btn, kb.nextSibling); else bar.appendChild(btn);
      btn.addEventListener('click', function () {
        panel.hidden = !panel.hidden;
        btn.setAttribute('aria-pressed', String(!panel.hidden));
        viewerEl.classList.toggle('ep-side', !panel.hidden);
        if (!panel.hidden) {
          var site = viewerEl.querySelector('.viewer-kbd');
          if (site && !site.hidden) { var kbBtn = bar.querySelector('.viewer-kb'); if (kbBtn) kbBtn.click(); }
        }
        setTimeout(relayout, 0);
      });
    }
  }

  // 원격 화면이 열리면 붙이고, 조작이 허용될 때만 [한글] 버튼을 보임
  setInterval(function () {
    var el = document.querySelector('.viewer');
    if (!el) return;
    attach(el);
    var v = viewer(), btn = el.querySelector('.ep-btn');
    if (btn) btn.hidden = !(v && v.control);
    if (panel && !panel.hidden && !(v && v.control)) { panel.hidden = true; el.classList.remove('ep-side'); if (btn) btn.setAttribute('aria-pressed', 'false'); relayout(); }
  }, 500);
})();
