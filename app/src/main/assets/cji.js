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
      } else if (isCons(c) && i + 1 < n && DBL[c + j[i + 1]] && !(i + 2 < n && isVowel(j[i + 2]))) {
        out += DBL[c + j[i + 1]]; i += 2; // PC 두벌식도 ㄱ+ㅅ 를 ㄳ 으로 합침
      } else { out += c; i++; }
    }
    return out;
  }

  var CYCLE = 800; // 같은 자음 키를 이 시간 안에 다시 누르면 다음 자음으로
  function Composer() { this.els = []; this.lastGroup = null; this.lastAt = 0; }
  Composer.prototype.cons = function (g, now) {
    var last = this.els[this.els.length - 1], list = GROUPS[g];
    if (now == null) now = Date.now();
    if (last && last.t === 'c' && last.g === g && this.lastGroup === g && now - this.lastAt < CYCLE) {
      last.i = (last.i + 1) % list.length; last.c = list[last.i];
    } else this.els.push({ t: 'c', g: g, i: 0, c: list[0] });
    this.lastGroup = g; this.lastAt = now;
  };
  Composer.prototype.stroke = function (s) {
    var last = this.els[this.els.length - 1];
    if (last && last.t === 'v') {
      if (last.s === '··' && s === '·') { last.s = '·'; this.lastGroup = null; return; } // 점 세 번 → 한 점
      var cand = last.s + s;
      if (VOWEL[cand] || PARTIAL[cand]) { last.s = cand; this.lastGroup = null; return; }
    }
    // ㆍ 다음에 바로 이어지지 않는 점은 새 모음으로
    this.els.push({ t: 'v', s: s });
    this.lastGroup = null;
  };
  /** 자음 바로 뒤 띄어쓰기 = 끊기 (같은 자음을 이어 칠 때). 끊었으면 true */
  Composer.prototype.brk = function (now) {
    var last = this.els[this.els.length - 1];
    if (now == null) now = Date.now();
    if (last && last.t === 'c' && this.lastGroup && now - this.lastAt < CYCLE) { this.lastGroup = null; return true; }
    return false;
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
    '.ep-cji{box-sizing:border-box;display:flex;flex-direction:column;gap:4px;padding:4px 4px max(4px,env(safe-area-inset-bottom));background:#0b0b0d;user-select:none;-webkit-user-select:none;-webkit-touch-callout:none;touch-action:none}' +
    '.ep-cji[hidden],.ep-pre[hidden]{display:none}' +
    '.ep-pre{display:flex;align-items:center;gap:6px;min-height:40px;padding:0 6px;border-radius:6px;background:#1c1d21;color:#f0eee9;font-size:17px}' +
    '.ep-pre span{flex:1;overflow:hidden;white-space:nowrap}.ep-pre span:empty::before{content:"입력하고 ↵ 를 누르면 PC 로 보냅니다";color:#77757a;font-size:13px}' +
    '.ep-grid{display:grid;gap:4px}.ep-k{display:flex;align-items:center;justify-content:center;height:46px;border-radius:6px;background:#2a2b30;color:#f0eee9;font-size:19px}' +
    '.ep-k.f{background:#1f2024;color:#c9c7c3;font-size:15px}.ep-k.on{background:#4a4f9a;color:#fff}.ep-k.down{background:#45474f}' +
    'button.ep-btn[aria-pressed="true"]{background:#3b3f7a!important;border-color:#9da5ff!important}' +
    '.viewer-bar button.ep-rot{white-space:nowrap}' +
    '.ep-rotmenu{position:fixed;z-index:2147483647;display:flex;flex-direction:column;gap:4px;padding:6px;background:#1f2233;border:1px solid #444a66;border-radius:10px;box-shadow:0 6px 20px rgba(0,0,0,.5)}' +
    '.ep-rotmenu button{all:unset;box-sizing:border-box;min-width:110px;padding:10px 14px;border-radius:8px;color:#e8eaf6;font:15px/1.2 system-ui,sans-serif;cursor:pointer}' +
    '.ep-rotmenu button[aria-pressed="true"]{background:#3b3f7a;color:#fff}' +
    '.ep-autorun textarea{box-sizing:border-box;width:100%;margin:6px 0;padding:8px;border-radius:8px;border:1px solid #444a66;background:#14151a;color:#f0eee9;font:15px/1.4 ui-monospace,monospace;resize:vertical}' +
    '.ep-auto-btns{display:flex;gap:8px;justify-content:flex-end}' +
    // 가로: 영상은 왼쪽 끝(높이 꽉), 자판은 오른쪽 남는 칸에 겹치지 않게
    '.viewer{--ep-pw:clamp(300px,calc(100vw - 133.34vh),50vw)}' +
    '@media (orientation: landscape) and (max-height: 600px){.viewer.ep-side .viewer-area{margin-right:var(--ep-pw)}' +
    '.ep-cji{position:absolute;right:0;top:0;bottom:0;width:var(--ep-pw);z-index:1;justify-content:flex-end;padding:6px max(6px,env(safe-area-inset-right)) 6px 6px}' +
    '.ep-k{height:40px;font-size:17px}.ep-pre{min-height:36px}}';
  try { var sh = new CSSStyleSheet(); sh.replaceSync(css); document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sh]); }
  catch (e) { try { var st = document.createElement('style'); st.textContent = css; document.head.appendChild(st); } catch (e2) { } }

  var comp = new Composer(), mode = 'ko', shift = false, prevMode = 'ko';
  var LAYOUT = {
    ko: [['ㅣ', 'ㆍ', 'ㅡ', '⌫'], ['ㄱㅋ', 'ㄴㄹ', 'ㄷㅌ', '↵'], ['ㅂㅍ', 'ㅅㅎ', 'ㅈㅊ', '.,?!'], ['!#1|한/영', 'ㅇㅁ', '␣', 'Esc']],
    en: [['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'], ['q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p'], ['a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l', '⌫'], ['⇧', 'z', 'x', 'c', 'v', 'b', 'n', 'm', '.', '↵'], ['!#1', '한/영', '␣', 'Esc']],
    sym: [['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'], ['!', '@', '#', '$', '%', '^', '&', '*', '(', ')'], ['-', '_', '=', '+', '/', '?', ':', ';', "'", '"'], [',', '.', '~', '[', ']', '<', '>', '\\', '|', '⌫'], ['BACK', '␣', 'Esc', '↵']]
  };
  var CONS_KEY = { 'ㄱㅋ': 'g', 'ㄴㄹ': 'n', 'ㄷㅌ': 'd', 'ㅂㅍ': 'b', 'ㅅㅎ': 's', 'ㅈㅊ': 'j', 'ㅇㅁ': 'o' };
  var STROKE = { 'ㅣ': 'ㅣ', 'ㆍ': '·', 'ㅡ': 'ㅡ' };
  var punctIdx = 0, punctAt = 0, PUNCT = ['.', ',', '?', '!'];

  var viewer = function () { try { return typeof remoteViewer !== 'undefined' ? remoteViewer : null; } catch (e) { return null; } };
  var toast = function (t) { try { var v = viewer(); if (v && typeof viewerToast === 'function') viewerToast(v, t); } catch (e) { } };
  function sendRaw(msg) { var v = viewer(); if (!v || typeof viewerSend !== 'function') return false; viewerSend(v, msg); return true; }

  // 키를 순서대로 조금씩 띄워 보냄 (PC 입력기가 따라오게)
  var queue = [], busy = false, shiftHeld = false;
  function pump() {
    if (!queue.length) { busy = false; return; }
    busy = true; var m = queue.shift();
    if (m.wait) { setTimeout(pump, m.wait); return; } // 단계 사이 쉬는 시간
    try {
      if (!sendRaw(m)) throw new Error('no viewer');
      if (m.k === 'Shift') shiftHeld = !!m.down;
    } catch (e) {
      // 보내기 실패: 남은 키는 버리고, 눌린 Shift 는 풀어 둠
      queue = [];
      if (shiftHeld) { try { sendRaw({ t: 'key', k: 'Shift', down: false }); } catch (e2) { } shiftHeld = false; }
    }
    setTimeout(pump, 12);
  }
  function enqueue(m) { queue.push(m); if (!busy) pump(); }
  function tap(k, withShift) {
    if (withShift) enqueue({ t: 'key', k: 'Shift', down: true });
    enqueue({ t: 'key', k: k, down: true }); enqueue({ t: 'key', k: k, down: false });
    if (withShift) enqueue({ t: 'key', k: 'Shift', down: false });
  }
  /** PC 한/영 키를 한 번 누름 (상태를 짐작하지 않고 누를 때마다 무조건) */
  function pcHangulKey() {
    var v = viewer(); if (!v || !v.control) return;
    enqueue({ t: 'key', k: 'HangulMode' }); v.hangul = !v.hangul; try { v.kbdBuild && v.kbdBuild(); } catch (e) { }
  }
  /** 조작 가능하면 true, 아니면 알림 띄우고 false */
  function canSend() {
    var v = viewer();
    if (v && v.control) return true;
    toast('PC 가 조작을 허용하지 않아 보낼 수 없습니다.');
    return false;
  }
  /** PC 한/영만 바꿈 (앱이 아는 상태와 PC 가 어긋났을 때 바로잡기) */
  function togglePcHangul() {
    var v = viewer(); if (!v || !canSend()) return;
    pcHangulKey();
    toast('PC 한/영만 한 번 눌렀습니다');
  }
  function sendText(text, withEnter) {
    var v = viewer();
    if (!v || !v.control) return;
    var keys = toKeys(text);
    for (var i = 0; i < keys.length; i++) {
      tap(keys[i].k, keys[i].shift);
    }
    if (withEnter) tap('Enter', false);
  }

  var panel, preview, grid;
  function refresh() {
    if (preview) { preview.textContent = comp.text(); preview.scrollLeft = preview.scrollWidth; }
    if (preview && preview.parentNode) preview.parentNode.hidden = mode !== 'ko';
  }
  /** 천지인에 쓰던 글자를 엔터 없이 먼저 보냄 (자판 전환 전) */
  function flush() { var t = comp.text(); if (t && viewer() && viewer().control) { comp.clear(); sendText(t, false); } }
  function build() {
    grid.innerHTML = '';
    var rows = LAYOUT[mode];
    rows.forEach(function (row) {
      var r = document.createElement('div');
      r.className = 'ep-grid';
      var cols = [];
      row.forEach(function (label) {
        cols.push(label === '␣' ? (mode === 'ko' ? '1fr' : '3fr') : '1fr');
      });
      r.style.gridTemplateColumns = cols.join(' ');
      row.forEach(function (label) {
        // 나뉜 칸은 한 칸 안에 작은 2칸을 넣어 위 줄과 세로선을 맞춤
        var host = r;
        if (label === '!#1|한/영') { host = document.createElement('div'); host.className = 'ep-grid'; host.style.gridTemplateColumns = '1fr 1fr'; r.appendChild(host); }
        (label === '!#1|한/영' ? ['!#1', '한/영'] : [label]).forEach(function (l) {
          var b = document.createElement('div');
          b.className = 'ep-k' + (/^(⌫|↵|⇧|!#1|한\/영|Esc|␣|BACK|\.,\?!)$/.test(l) ? ' f' : '');
          if (l === '⇧' && shift) b.className += ' on';
          b.textContent = l === '␣' ? '' : l === 'BACK' ? (prevMode === 'en' ? 'abc' : '가') : (mode === 'en' && shift && l.length === 1 && /[a-z]/.test(l) ? l.toUpperCase() : l);
          b.dataset.k = l;
          host.appendChild(b);
        });
      });
      grid.appendChild(r);
    });
  }
  function press(l) {
    var now = Date.now();
    // 영문·기호: 누르는 즉시 PC 로
    if (mode !== 'ko') {
      if (l === '한/영') { // 영문 → 천지인, PC 한/영도 전환
        mode = 'ko'; shift = false; build(); refresh();
        pcHangulKey();
        return;
      }
      if (l === '!#1' || l === 'BACK') { if (mode === 'sym') { mode = prevMode; } else { prevMode = mode; mode = 'sym'; } shift = false; build(); refresh(); return; }
      if (l === '⇧') { shift = !shift; build(); return; }
      if (!canSend()) return;
      if (l === '↵') { tap('Enter', false); return; }
      if (l === '⌫') { tap('Backspace', false); return; }
      if (l === 'Esc') { tap('Escape', false); return; }
      if (l === '␣') { tap(' ', false); return; }
      if (l.length === 1) {
        var ch = mode === 'en' && shift && /[a-z]/.test(l) ? l.toUpperCase() : l;
        toKeys(ch).forEach(function (kk) { tap(kk.k, kk.shift); });
        if (shift) { shift = false; build(); }
      }
      return;
    }
    if (l === '↵') { if (!canSend()) return; var t = comp.text(); comp.clear(); refresh(); sendText(t, true); return; }
    if (l === '⌫') { if (!comp.back()) { if (canSend()) tap('Backspace', false); } refresh(); return; }
    if (l === 'Esc') { if (canSend()) tap('Escape', false); return; } // 쓰던 글자는 지우지 않음
    if (l === '한/영') {
      // 쓰던 한글을 먼저 보내고, 자판 전환과 함께 PC 한/영도 바로 전환
      flush(); mode = 'en'; shift = false; build(); refresh();
      pcHangulKey();
      return;
    }
    if (l === '!#1') { flush(); prevMode = 'ko'; mode = 'sym'; build(); refresh(); return; }
    if (l === '␣') { if (!comp.brk(now)) comp.char(' '); refresh(); return; }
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

  var LONG = 500;          // 한/영 길게 = PC 한/영만 전환
  var REPEAT_DELAY = 400, REPEAT_EVERY = 70; // ⌫ 길게 = 반복 지우기

  /** 패널(자판)이 없으면 만들어 붙임 */
  function ensurePanel(viewerEl) {
    var p = viewerEl.querySelector('.ep-cji');
    if (p) { panel = p; preview = p.querySelector('.ep-pre span'); grid = p.querySelector('.ep-keys'); return; }
    panel = document.createElement('div'); panel.className = 'ep-cji'; panel.hidden = true;
    var pre = document.createElement('div'); pre.className = 'ep-pre';
    preview = document.createElement('span'); pre.appendChild(preview);
    grid = document.createElement('div'); grid.className = 'ep-keys'; grid.style.display = 'flex'; grid.style.flexDirection = 'column'; grid.style.gap = '4px';
    panel.appendChild(pre); panel.appendChild(grid);
    viewerEl.appendChild(panel);
    comp.clear(); mode = 'ko'; shift = false; build(); refresh();

    // 손가락마다 따로 추적 (두 손가락 눌림 표시 남지 않게)
    var touches = {};
    grid.addEventListener('pointerdown', function (e) {
      var b = e.target.closest('.ep-k'); if (!b) return;
      e.preventDefault(); b.classList.add('down');
      try { navigator.vibrate && navigator.vibrate(8); } catch (x) { }
      var k = b.dataset.k, t = { b: b, k: k, timer: null, rep: null, done: false, at: Date.now() };
      touches[e.pointerId] = t;
      if (k === '한/영') {
        t.timer = setTimeout(function () { t.done = true; togglePcHangul(); try { navigator.vibrate && navigator.vibrate(30); } catch (x) { } }, LONG);
        return; // 짧게 눌렀는지는 손을 뗄 때 판단
      }
      press(k);
      if (k === '⌫') t.timer = setTimeout(function () { t.rep = setInterval(function () { press('⌫'); }, REPEAT_EVERY); }, REPEAT_DELAY);
    });
    var end = function (e, cancelled) {
      var t = touches[e.pointerId]; if (!t) return;
      delete touches[e.pointerId];
      clearTimeout(t.timer); clearInterval(t.rep);
      t.b.classList.remove('down');
      if (t.k === '한/영' && !t.done) {
        if (Date.now() - t.at >= LONG - 150) togglePcHangul(); // 길게 누르다 취소돼도 길게 누름으로
        else if (!cancelled) press('한/영');
      }
    };
    grid.addEventListener('pointerup', function (e) { end(e, false); });
    grid.addEventListener('pointercancel', function (e) { end(e, true); });
    grid.addEventListener('contextmenu', function (e) { e.preventDefault(); });
  }

  var selfClick = false;
  /** 천지인 패널 닫기 */
  function closePanel(viewerEl) {
    var p = viewerEl.querySelector('.ep-cji'); if (!p || p.hidden) return;
    p.hidden = true; viewerEl.classList.remove('ep-side');
    var b = viewerEl.querySelector('.ep-btn'); if (b) b.setAttribute('aria-pressed', 'false');
    setTimeout(relayout, 0);
  }
  /** 사이트 자판(⌨) 버튼을 누르면 천지인은 닫음 (둘이 같이 켜지지 않게) */
  function watchSiteKb(viewerEl) {
    var bar = viewerEl.querySelector('.viewer-bar');
    if (!bar || bar.__epKb) return;
    bar.__epKb = true;
    bar.addEventListener('click', function (e) {
      if (selfClick || !e.target.closest('.viewer-kb')) return;
      closePanel(viewerEl);
    }, true);
  }

  // ── 화면 방향 버튼: ↻ 자동 → ▯ 세로 → ▭ 가로 (앱이 폰 화면 방향을 고정). 고른 값은 기억 ──
  var ORIENT = ['auto', 'port', 'land'], ORIENT_TEXT = { auto: '↻ 자동', port: '▯ 세로', land: '▭ 가로' };
  function orientMode() { try { var m = localStorage.getItem('epOrient'); return ORIENT.indexOf(m) >= 0 ? m : 'auto'; } catch (e) { return 'auto'; } }
  function tellApp(m) { try { console.log('__ep:orient:' + m); } catch (e) { } } // 앱이 이 기록을 보고 방향을 바꿈
  // 버튼을 누르면 [자동 / 세로 / 가로] 메뉴가 뜨고 하나를 고름. 바깥을 누르면 닫힘
  function closeOrientMenu() { var x = document.querySelector('.ep-rotmenu'); if (x) x.remove(); }
  function toggleOrientMenu(btn) {
    if (document.querySelector('.ep-rotmenu')) { closeOrientMenu(); return; }
    var r = btn.getBoundingClientRect(), cur = orientMode();
    var menu = document.createElement('div');
    menu.className = 'ep-rotmenu';
    ORIENT.forEach(function (m) {
      var it = document.createElement('button');
      it.type = 'button'; it.textContent = ORIENT_TEXT[m] + (m === cur ? '  ✓' : '');
      if (m === cur) it.setAttribute('aria-pressed', 'true');
      it.addEventListener('click', function (e) {
        e.stopPropagation();
        try { localStorage.setItem('epOrient', m); } catch (er) { }
        btn.textContent = ORIENT_TEXT[m];
        closeOrientMenu();
        tellApp(m);
      });
      menu.appendChild(it);
    });
    menu.style.top = Math.round(r.bottom + 4) + 'px';
    document.body.appendChild(menu);
    // 화면 밖으로 안 나가게 가로 위치 맞춤
    var w = menu.offsetWidth, left = Math.min(Math.max(4, r.left), window.innerWidth - w - 4);
    menu.style.left = Math.round(left) + 'px';
  }
  document.addEventListener('pointerdown', function (e) {
    if (!e.target.closest || (!e.target.closest('.ep-rotmenu') && !e.target.closest('.ep-rot'))) closeOrientMenu();
  }, true);
  window.addEventListener('resize', closeOrientMenu);

  function ensureOrientButton(viewerEl) {
    var bar = viewerEl.querySelector('.viewer-bar');
    if (!bar || bar.querySelector('.ep-rot')) return;
    var btn = document.createElement('button');
    btn.type = 'button'; btn.className = 'ep-rot';
    var m = orientMode();
    btn.textContent = ORIENT_TEXT[m];
    var macro = bar.querySelector('.viewer-macro'), more = bar.querySelector('.viewer-more');
    // [매크로] 바로 뒤 (없으면 [⋯] 앞)
    if (macro && macro.nextSibling) bar.insertBefore(btn, macro.nextSibling);
    else if (more) bar.insertBefore(btn, more); else bar.appendChild(btn);
    btn.addEventListener('click', function (e) { e.stopPropagation(); toggleOrientMenu(btn); });
    tellApp(m); // 원격을 열 때 기억해 둔 방향 적용
  }

  /** 상단 줄에 [천지인] 버튼이 없으면 붙임 (사이트가 줄을 다시 그려도 다시 붙음) */
  function ensureButton(viewerEl) {
    var bar = viewerEl.querySelector('.viewer-bar');
    if (!bar || bar.querySelector('.ep-btn')) return;
    var btn = document.createElement('button');
    btn.type = 'button'; btn.className = 'ep-btn'; btn.textContent = '천지인';
    var p0 = viewerEl.querySelector('.ep-cji');
    btn.setAttribute('aria-pressed', String(!!(p0 && !p0.hidden)));
    var kb = bar.querySelector('.viewer-kb');
    if (kb && kb.nextSibling) bar.insertBefore(btn, kb.nextSibling); else bar.appendChild(btn);
    btn.addEventListener('click', function () {
      var p = viewerEl.querySelector('.ep-cji'); if (!p) return;
      p.hidden = !p.hidden;
      btn.setAttribute('aria-pressed', String(!p.hidden));
      viewerEl.classList.toggle('ep-side', !p.hidden);
      if (!p.hidden) {
        var site = viewerEl.querySelector('.viewer-kbd');
        var b2 = viewerEl.querySelector('.viewer-bar');
        if (site && !site.hidden) { var kbBtn = b2 && b2.querySelector('.viewer-kb'); if (kbBtn) { selfClick = true; try { kbBtn.click(); } finally { selfClick = false; } } }
      }
      setTimeout(relayout, 0);
    });
  }

  // ── 사이트 기본 자판의 Ctrl·Alt·Shift·윈도우 키: 누르면 켜진 채로 있다가, 다른 키를 하나 누르면 자동으로 풀림 ──
  // (사이트는 다시 누를 때까지 계속 눌린 채 둠. 윈도우 키는 원래 한 번 누름이라 Win+R 같은 조합이 안 됐음)
  var MODS = { Control: 1, Alt: 1, Shift: 1, Meta: 1 };
  var NOT_KEYS = { fn: 1, game: 1, full: 1 }; // 자판 모양만 바꾸는 버튼
  function releaseMods(v) {
    if (!v || !v.sticky || !v.sticky.size) return;
    v.sticky.forEach(function (k) { try { viewerSend(v, { t: 'key', k: k, down: false }); } catch (e) { } });
    v.sticky.clear();
    try { v.kbdBuild && v.kbdBuild(); } catch (e) { } // 눌림 표시·Shift 글자 되돌림
  }
  function metaBtn(e) {
    var b = e.target && e.target.closest && e.target.closest('.viewer-kbd button');
    var v = viewer();
    return b && v && v.control && v.sticky && b.dataset.key === 'Meta' ? b : null; // 사이트 구조가 바뀌면(sticky 없음) 손대지 않음
  }
  // 윈도우 키는 누름·뗌·클릭 모두 사이트에 넘기지 않음 (사이트가 따로 한 번 더 누르지 않게)
  ['pointerup', 'pointercancel', 'click'].forEach(function (t) {
    document.addEventListener(t, function (e) { if (metaBtn(e)) { e.preventDefault(); e.stopImmediatePropagation(); } }, true);
  });
  document.addEventListener('pointerdown', function (e) {
    var b = metaBtn(e);
    if (!b) return;
    var v = viewer();
    // 윈도우 키: 사이트 대신 처리 (Ctrl·Alt·Shift 처럼 켜 두기)
    e.preventDefault(); e.stopImmediatePropagation();
    var on = !v.sticky.has('Meta');
    if (on) v.sticky.add('Meta'); else v.sticky.delete('Meta');
    try { viewerSend(v, { t: 'key', k: 'Meta', down: on }); } catch (x) { }
    b.setAttribute('aria-pressed', String(on));
    try { navigator.vibrate && navigator.vibrate(8); } catch (x) { }
  }, true);
  document.addEventListener('pointerup', function (e) {
    var b = e.target && e.target.closest && e.target.closest('.viewer-kbd button');
    if (!b) return;
    var k = b.dataset.key;
    if (!k || MODS[k] || NOT_KEYS[k]) return;
    // 일반 키를 뗀 뒤(사이트가 키 뗌을 보낸 다음) 켜 둔 조합 키를 모두 풂
    setTimeout(function () { releaseMods(viewer()); }, 30);
  }, true);

  // 원격을 끄면(끝내기·페이지 닫힘) 눌려 있던 키를 무조건 모두 풂 (PC 에 Ctrl·Shift 등이 눌린 채 남지 않게)
  function releaseEverything() {
    var v = viewer();
    if (!v) return;
    releaseMods(v);
    try { v.releaseAll && v.releaseAll(); } catch (e) { } // 사이트 쪽: 누르고 있던 키·마우스 버튼까지
    queue = [];
    if (shiftHeld) { try { sendRaw({ t: 'key', k: 'Shift', down: false }); } catch (e) { } shiftHeld = false; }
  }
  window.__epReleaseKeys = releaseEverything; // 앱이 화면을 닫기 직전에 부름
  // 끝내기: 사이트가 연결을 닫기 전에(누르는 순간) 먼저 키를 풂
  ['pointerdown', 'click'].forEach(function (t) {
    document.addEventListener(t, function (e) {
      if (e.target && e.target.closest && e.target.closest('.viewer-close')) releaseEverything();
    }, true);
  });
  window.addEventListener('pagehide', releaseEverything);

  // ===== 로드 후 자동 입력 (원격이 열려 있는 동안: War3 를 다시 켜고 로드가 끝나면 정한 순서대로 입력) =====
  var AUTO_DEFAULT = '!cmd 1\n!cmd 2\nF1\nCtrl+1\nF8\nCtrl+2';
  function autoGet() {
    var on = false, steps = AUTO_DEFAULT;
    try { on = localStorage.getItem('epAutoOn') === '1'; var t = localStorage.getItem('epAutoSteps'); if (t != null) steps = t; } catch (e) { }
    return { on: on, steps: steps };
  }
  var KEY_ALIAS = { esc: 'Escape', escape: 'Escape', enter: 'Enter', tab: 'Tab', space: ' ', del: 'Delete', delete: 'Delete' };
  /** 한 줄 → 키 조합 (Ctrl+1 · F1 · Esc · a) 이면 그 키, 아니면 null (= 채팅으로 보낼 글) */
  function parseKey(line) {
    var parts = line.split('+').map(function (x) { return x.trim(); });
    if (!parts.length || parts.some(function (x) { return !x; })) return null;
    var mods = [], last = parts.pop().toLowerCase(), k = null;
    for (var i = 0; i < parts.length; i++) {
      var m = parts[i].toLowerCase();
      if (m === 'ctrl' || m === 'control') mods.push('Control');
      else if (m === 'alt') mods.push('Alt');
      else if (m === 'shift') mods.push('Shift');
      else return null;
    }
    if (/^f([1-9]|1[0-2])$/.test(last)) k = last.toUpperCase();
    else if (KEY_ALIAS[last]) k = KEY_ALIAS[last];
    else if (/^[a-z0-9]$/.test(last)) k = last;
    return k ? { mods: mods, k: k } : null;
  }
  /** 정한 순서대로 PC 로 보냄. 채팅 = Enter → 글 → Enter, 키 = (Ctrl 등 누른 채) 한 번 */
  function runAuto(steps) {
    var v = viewer();
    if (!v || !v.control) { toast('PC 가 조작을 허용하지 않아 자동 입력을 못 했습니다.'); return false; }
    var lines = String(steps || '').split('\n').map(function (x) { return x.trim(); }).filter(Boolean);
    if (!lines.length) return false;
    lines.forEach(function (line) {
      var key = parseKey(line);
      if (key) {
        key.mods.forEach(function (m) { enqueue({ t: 'key', k: m, down: true }); });
        enqueue({ t: 'key', k: key.k, down: true }); enqueue({ t: 'key', k: key.k, down: false });
        key.mods.slice().reverse().forEach(function (m) { enqueue({ t: 'key', k: m, down: false }); });
        enqueue({ wait: 300 });
      } else {
        tap('Enter', false); enqueue({ wait: 250 });
        sendText(line, false); enqueue({ wait: 150 });
        tap('Enter', false); enqueue({ wait: 600 }); // 명령이 처리될 틈
      }
    });
    return true;
  }
  /** 지금 이 원격 창이 보는 War3 창의 상태 (사이트가 받은 값) */
  function paneStatus(v) {
    try {
      var k = String(v.key || '').split(':'), d = devices.get(k[0]);
      var panes = d && d.live && d.live.status && d.live.status.panes || [];
      for (var i = 0; i < panes.length; i++) if (String(panes[i].index) === k[1]) return panes[i];
    } catch (e) { }
    return null;
  }
  /** 로드 끝남 = War3 연결 + 캐릭터 레벨이 잡힘 (로드 전엔 없음) */
  function loaded(p) { return !!(p && p.connected && p.heroStats && p.heroStats.level > 1); }
  /** 0.5초마다: 로드 안 된 상태를 본 뒤 로드가 끝나면 5초 기다렸다가 한 번 실행 */
  function watchAuto(v) {
    var a = v.__epAuto || (v.__epAuto = { seenOff: false, since: 0, done: false });
    var p = paneStatus(v), isLoaded = loaded(p);
    if (!isLoaded) { a.seenOff = true; a.since = 0; a.done = false; return; }
    if (!a.seenOff || a.done) return; // 원격을 열 때 이미 로드돼 있던 판은 건드리지 않음
    var cfg = autoGet();
    if (!cfg.on) return;
    if (!a.since) { a.since = Date.now(); toast('로드 끝남 · 5초 뒤 자동 입력'); return; }
    if (Date.now() - a.since < 5000) return; // 게임이 자리 잡을 틈
    a.done = true;
    if (runAuto(cfg.steps)) toast('자동 입력을 보냈습니다');
  }

  function ensureAutoMenu(viewerEl) {
    var menu = viewerEl.querySelector('.viewer-menu'), v = viewer();
    if (!menu) return;
    var item = menu.querySelector('.ep-auto-item');
    if (!item) {
      item = document.createElement('button');
      item.type = 'button'; item.className = 'ep-auto-item'; item.textContent = '로드 후 자동 입력';
      menu.appendChild(item);
      item.addEventListener('click', function (e) { e.stopPropagation(); menu.hidden = true; openAutoDialog(viewerEl); });
    }
    item.hidden = !(v && v.control);
  }
  function openAutoDialog(viewerEl) {
    var d = viewerEl.querySelector('.ep-autorun');
    if (!d) {
      d = document.createElement('div');
      d.className = 'viewer-dialog ep-autorun';
      d.innerHTML = '<div class="viewer-dialog-box" role="dialog" aria-label="로드 후 자동 입력">' +
        '<div class="viewer-dialog-head"><b>로드 후 자동 입력</b><button type="button" class="viewer-dialog-close" aria-label="닫기">×</button></div>' +
        '<label><input type="checkbox" name="epAutoOn"> 로드가 끝나면 자동으로 입력</label>' +
        '<textarea name="epAutoSteps" rows="7" spellcheck="false" autocomplete="off"></textarea>' +
        '<p class="viewer-dialog-desc">한 줄에 하나씩 위에서부터 보냅니다. 키는 F1 · Ctrl+1 · Esc 처럼, 그 밖의 줄은 채팅(Enter → 글 → Enter)으로 보냅니다. 원격이 열려 있는 동안 War3 를 (다시) 켜고 로드가 끝나면 5초 뒤 한 번 실행합니다.</p>' +
        '<div class="ep-auto-btns"><button type="button" class="macro-toggle ep-auto-run">지금 실행</button><button type="button" class="macro-toggle ep-auto-save">저장</button></div>' +
        '</div>';
      viewerEl.appendChild(d);
      d.addEventListener('click', function (e) { if (e.target === d || e.target.closest('.viewer-dialog-close')) d.hidden = true; });
      d.querySelector('.ep-auto-save').addEventListener('click', function () {
        try {
          localStorage.setItem('epAutoOn', d.querySelector('[name="epAutoOn"]').checked ? '1' : '0');
          localStorage.setItem('epAutoSteps', d.querySelector('[name="epAutoSteps"]').value);
        } catch (e) { }
        d.hidden = true; toast('저장했습니다');
      });
      d.querySelector('.ep-auto-run').addEventListener('click', function () {
        d.hidden = true;
        if (runAuto(d.querySelector('[name="epAutoSteps"]').value)) toast('자동 입력을 보냈습니다');
      });
    }
    var cfg = autoGet();
    d.querySelector('[name="epAutoOn"]').checked = cfg.on;
    d.querySelector('[name="epAutoSteps"]').value = cfg.steps;
    d.hidden = false;
  }

  // 원격 화면이 열리면 붙이고, 조작이 허용될 때만 [천지인] 버튼을 보임
  setInterval(function () {
    var el = document.querySelector('.viewer');
    if (!el) return;
    ensurePanel(el); ensureButton(el); ensureOrientButton(el); ensureAutoMenu(el); watchSiteKb(el);
    try { var vv = viewer(); if (vv) watchAuto(vv); } catch (e) { }
    // 그 밖의 경로로 사이트 자판이 열려도 천지인은 닫음
    var site = el.querySelector('.viewer-kbd');
    if (site && !site.hidden && panel && !panel.hidden) closePanel(el);
    var v = viewer(), btn = el.querySelector('.ep-btn');
    if (btn) btn.hidden = !(v && v.control);
    if (panel && !panel.hidden && !(v && v.control)) { panel.hidden = true; el.classList.remove('ep-side'); if (btn) btn.setAttribute('aria-pressed', 'false'); relayout(); }
  }, 500);
})();
