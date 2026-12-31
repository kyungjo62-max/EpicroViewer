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

  var isHangul = function (c) { return /[\u3131-\u318e\uac00-\ud7a3]/.test(c); };
  var PASTE_MAX = 1000; // 한 번에 붙여넣는 글자 수 (키로 하나씩 치는 것이라 길면 오래 걸림)
  /** 폰에서 복사한 글 → PC 에 칠 수 있는 글자만. 줄바꿈·탭은 빈칸(게임 채팅에서 Enter 는 보내기라). skip = 뺀 글자 수, cut = 길어서 자름 */
  function cleanPaste(s) {
    s = String(s == null ? '' : s);
    try { s = s.normalize('NFC'); } catch (e) { }
    s = s.replace(/[\u200b-\u200d\ufeff\ufe0f]/g, '').replace(/\r\n?|[\n\t\u00a0\u3000]/g, ' ').replace(/[\u2018\u2019]/g, "'").replace(/[\u201c\u201d]/g, '"').replace(/[\u2013\u2014]/g, '-').replace(/\u2026/g, '...').trim();
    var out = '', skip = 0, chars = Array.from(s);
    for (var i = 0; i < chars.length; i++) { if (toKeys(chars[i]).length) out += chars[i]; else skip++; }
    return { text: out.slice(0, PASTE_MAX), skip: skip, cut: out.length > PASTE_MAX };
  }

  var core = { Composer: Composer, render: render, toKeys: toKeys, cleanPaste: cleanPaste };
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
    '#epOffline{display:flex;align-items:center;gap:12px;margin:0 0 12px;padding:12px 14px;border:1px solid var(--warn,#dcae5c);border-radius:8px;background:color-mix(in srgb,var(--warn,#dcae5c) 10%,transparent);color:var(--text,#e9e8e6);font-size:14px;line-height:1.4}' +
    '#epOffline[hidden]{display:none}#epOffline span{flex:1}#epOffline small{color:var(--muted,#8d8b87);font-size:12px}' +
    '#epOffline button{flex:none;min-height:40px;padding:0 14px;border:0;border-radius:8px;background:var(--warn,#dcae5c);color:#111;font-weight:700;white-space:nowrap}' +
    '.ep-chat-ov{position:absolute;left:1%;top:12.5%;display:flex;gap:.35em;z-index:2;pointer-events:none}' +
    '.ep-chat-ov[hidden]{display:none}' +
    '.ep-chat-ov button{pointer-events:auto;min-height:0;margin:0;padding:.15em .45em;border:1px solid rgba(200,168,90,.85);border-radius:.25em;background:rgba(0,0,0,.6);color:#ffd75e;font:600 1em/1.15 system-ui,sans-serif;white-space:nowrap;touch-action:none}' +
    '.ep-chat-ov button:active{background:rgba(90,70,20,.85)}' +
    '.ep-arow{display:flex;align-items:center;gap:10px;min-height:48px}.ep-arow .macro-name,.ep-arow .macro-state{white-space:nowrap}.ep-arow .macro-state{flex:1;font-variant-numeric:tabular-nums}' +
    // 사이트는 select 를 폭 100% 로 둠 → 줄이 깨지지 않게 글자 폭만
    '.ep-arow select{flex:none;width:auto!important;min-height:36px;padding:0 6px;border:1px solid #3a3d6e;border-radius:8px;background:#1f2024;color:#f0eee9;font-size:14px}.ep-arow select[hidden]{display:none}' +
    '.ep-auto-pill{position:absolute;left:50%;top:8px;transform:translateX(-50%);z-index:3;display:flex;align-items:center;gap:8px;padding:6px 12px;border:1px solid #6e3a3a;border-radius:999px;background:rgba(92,43,43,.92);color:#fff;font:600 14px/1.2 system-ui,sans-serif;white-space:nowrap;touch-action:none}' +
    '.ep-auto-pill[hidden],.ep-auto-pill button[hidden]{display:none}.ep-auto-pill b{font-variant-numeric:tabular-nums}' +
    '.ep-auto-pill button{all:unset;padding:5px 10px;border-radius:999px;background:rgba(255,255,255,.14);cursor:pointer}.ep-auto-pill button:active{background:rgba(255,255,255,.28)}' +
    // 안드로이드 글자 메뉴(복사·붙여넣기)와 같은 모양
    '.ep-paste{position:absolute;z-index:4;margin:0;height:52px;padding:0 24px;border:0;border-radius:999px;background:#e4e4e6;color:#1f1f21;font:500 17px/1.2 system-ui,sans-serif;white-space:nowrap;box-shadow:0 2px 8px rgba(0,0,0,.35);touch-action:none}.ep-paste:active{background:#cfcfd2}' +
    '.ep-auto-pill.paused{border-color:#6a6d80;background:rgba(40,42,52,.94)}.ep-auto-pill.paused .go{background:#2b2e5c;border:1px solid #3a3d6e}' +
    '.ep-qhead{margin:6px 0 0;font-size:13px;font-weight:700;color:#9aa0a6}.ep-cellq{margin-top:6px;padding-top:6px;border-top:1px solid #3c4043}.viewer-quality .viewer-dialog-box{max-height:calc(100% - 32px);overflow-y:auto}' +
    '@media (orientation: portrait){.viewer-bar{gap:5px;padding-left:6px;padding-right:6px}.viewer-bar>button{padding:0 10px}.viewer-bar>button.viewer-kb{min-width:44px}}' +
    '.ep-rotmenu{position:fixed;z-index:2147483647;display:flex;flex-direction:column;gap:4px;padding:6px;background:#1f2233;border:1px solid #444a66;border-radius:10px;box-shadow:0 6px 20px rgba(0,0,0,.5)}' +
    '.ep-rotmenu button{all:unset;box-sizing:border-box;min-width:110px;padding:10px 14px;border-radius:8px;color:#e8eaf6;font:15px/1.2 system-ui,sans-serif;cursor:pointer}' +
    '.ep-rotmenu button[aria-pressed="true"]{background:#3b3f7a;color:#fff}' +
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
  // 사이트 viewerSend 는 연결이 닫혀 있으면 오류 없이 버림 → 여기서 먼저 확인해 "못 보냄"으로 (그래야 기억했다가 다음 원격 때 뗌)
  // channel 항목 자체가 없으면(사이트 구조가 바뀜) 확인할 수 없어 그냥 보냄
  function sendRaw(msg) {
    var v = viewer(); if (!v || typeof viewerSend !== 'function') return false;
    if ('channel' in v && !(v.channel && v.channel.readyState === 'open')) return false;
    viewerSend(v, msg); return true;
  }

  // 키를 순서대로 조금씩 띄워 보냄 (PC 입력기가 따라오게)
  var queue = [], busy = false, held = {}; // held: 이 자판이 눌렀는데 아직 뗌을 못 보낸 키 (Shift·Alt·숫자패드 등)
  var siteHeld = {}; // 사이트 자판에서 손가락으로 누르고 있는 키 (뗄 때까지)
  var HELD_NOW = 'epHeldNow';
  /** 지금 PC 에 눌려 있는 키를 기록해 둠 (웹 화면이 갑자기 죽어도 다음 원격 시작 때 뗌) */
  function persistHeld() {
    var o = {}, v = viewer();
    Object.keys(held).forEach(function (k) { o[k] = 1; });
    Object.keys(siteHeld).forEach(function (k) { o[k] = 1; });
    try { if (v && v.sticky) v.sticky.forEach(function (k) { o[k] = 1; }); } catch (e) { }
    var s = JSON.stringify(o);
    if (s === persistHeld.last) return;
    persistHeld.last = s;
    try { if (s === '{}') localStorage.removeItem(HELD_NOW); else localStorage.setItem(HELD_NOW, s); } catch (e) { }
  }
  var pressing = []; // 천지인 자판에서 누르고 있는 손가락 (⌫ 길게 = 반복 지우기 등)
  /** 누르고 있던 천지인 키의 반복·길게 누름을 모두 멈춤 (원격이 닫히거나 홈으로 나갈 때: 손을 뗀 것과 같음) */
  function stopPressing() {
    pressing.forEach(function (t) { clearTimeout(t.timer); clearInterval(t.rep); t.dead = true; try { t.b.classList.remove('down'); } catch (e) { } });
    pressing = [];
  }
  function pump() {
    if (!queue.length) { busy = false; return; }
    busy = true; var m = queue.shift();
    if (m.wait) { setTimeout(pump, m.wait); return; } // 채팅 열림·처리를 기다리는 틈
    if (m.fn) { m.fn(); pump(); return; } // 여기까지 보냈음을 알림 (붙여넣기)
    try {
      if (!sendRaw(m)) throw new Error('no viewer');
      if (m.t === 'key' && m.down === true) { held[m.k] = 1; delete stuck[m.k]; persistHeld(); }
      else if (m.t === 'key' && m.down === false) { delete held[m.k]; persistHeld(); }
    } catch (e) {
      // 보내기 실패: 남은 키는 버리고, 눌린 채인 키는 모두 뗌
      queue = [];
      releaseHeld();
    }
    setTimeout(pump, 12);
  }
  /** 이 자판이 눌러 둔 키를 모두 뗌. 연결이 잠깐 끊겨 못 보냈으면 0.5초마다 다시 (최대 10초) */
  var stuck = {}, stuckTimer = null, stuckTries = 0;
  function releaseHeld() {
    Object.keys(held).forEach(function (k) { stuck[k] = 1; });
    held = {}; stuckTries = 0;
    retryStuck();
  }
  function retryStuck() {
    clearTimeout(stuckTimer); stuckTimer = null;
    Object.keys(stuck).forEach(function (k) {
      var ok = false;
      try { ok = sendRaw({ t: 'key', k: k, down: false }); } catch (e) { }
      if (ok) delete stuck[k];
    });
    if (!Object.keys(stuck).length) return;
    if (stuckTries++ < 20) stuckTimer = setTimeout(retryStuck, 500); else { saveStuck(Object.keys(stuck)); stuck = {}; } // 끝내 못 뗌: 다음 원격 때
  }
  // 연결이 끊겨 PC 에 눌린 채 남았을 수 있는 키: 기억해 두었다가 다음에 원격(조작)을 시작할 때 먼저 뗌
  var SAVE_KEY = 'epStuckKeys';
  function saveStuck(keys) {
    if (!keys || !keys.length) return;
    try { var o = JSON.parse(localStorage.getItem(SAVE_KEY) || '{}'); keys.forEach(function (k) { o[k] = 1; }); localStorage.setItem(SAVE_KEY, JSON.stringify(o)); } catch (e) { }
  }
  function enqueue(m) {
    if (!busy && !queue.length) { var v = viewer(); if (v && v.sticky && v.sticky.size) releaseMods(v); } // 천지인·채팅으로 칠 때 Win·Shift 등이 같이 눌리지 않게
    queue.push(m); if (!busy) pump();
  }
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

  // ===== 채팅 명령 빠른 버튼 ([매크로] 메뉴 안): Enter → 글 → Enter =====
  var CHAT_CMDS = ['!cmd 1', '!cmd 2', '!cmd 3', '-save', '-retimer'];
  /** Alt 코드로 한 글자씩 (Alt 누른 채 숫자패드로 문자 번호, 예 c = Alt+99). PC 입력기를 거치지 않아 한/영 상태와 상관없이 영어로 나옴 (폰에서 확인 2026-12-14) */
  function sendTextAlt(text) {
    for (var i = 0; i < text.length; i++) {
      var ch = text.charAt(i), code = text.charCodeAt(i);
      if (ch === ' ') { tap(' ', false); continue; }
      if (code < 33 || code > 126) continue; // 영문·숫자·기호만
      altChar(code);
    }
  }
  function altChar(code) {
    enqueue({ t: 'key', k: 'Alt', down: true });
    String(code).split('').forEach(function (d) {
      enqueue({ t: 'key', k: 'Numpad' + d, down: true }); enqueue({ t: 'key', k: 'Numpad' + d, down: false });
    });
    enqueue({ t: 'key', k: 'Alt', down: false });
  }
  function sendChat(text) {
    if (!canSend()) return;
    tap('Enter', false); enqueue({ wait: 200 });
    sendTextAlt(text); enqueue({ wait: 100 });
    tap('Enter', false);
    toast('보냄: ' + text);
  }
  // 게임 화면 위에 바로 (왼쪽 위 영웅 초상화·교환/조합 줄 바로 아래, 채팅창·게임 안내 글을 안 가리게): 영상과 같이 확대·이동됨
  function onGameScreen(viewerEl) {
    var on = viewerEl.querySelector('.viewer-screens button[aria-pressed="true"]');
    return !on || /^창\s*\d/.test(on.textContent || ''); // 모니터 전체를 볼 땐 숨김
  }
  function ensureChatOverlay(viewerEl) {
    var stage = viewerEl.querySelector('.viewer-stage'), v = viewer();
    if (!stage) return;
    var ov = stage.querySelector('.ep-chat-ov');
    if (!ov) {
      ov = document.createElement('div');
      ov.className = 'ep-chat-ov';
      CHAT_CMDS.forEach(function (c) {
        var b = document.createElement('button'); b.type = 'button'; b.textContent = c;
        // 영상 조작(클릭·드래그·확대)으로 넘어가지 않게 여기서 막음
        ['pointerdown', 'pointerup', 'pointermove', 'mousedown', 'touchstart'].forEach(function (t) {
          b.addEventListener(t, function (e) { e.stopPropagation(); if (t === 'pointerdown') e.preventDefault(); });
        });
        b.addEventListener('click', function (e) { e.stopPropagation(); sendChat(c); });
        ov.appendChild(b);
      });
      stage.appendChild(ov);
    }
    ov.hidden = !(v && v.control && onGameScreen(viewerEl));
    var fs = Math.max(9, Math.round((parseFloat(stage.style.width) || 0) * 0.022)); // 게임 글자 크기쯤 (영상 폭 기준, 화면 배치를 다시 읽지 않음)
    if (ov.__fs !== fs) { ov.__fs = fs; ov.style.fontSize = fs + 'px'; }
  }

  // ===== 오토 마우스 ([매크로] 메뉴): 시작할 때 마우스 자리를 기억해 그 자리만 고른 횟수만큼 왼쪽 클릭, 다 하면 저절로 꺼짐 =====
  // 앱을 나가거나·원격이 끊기거나·보는 화면이 바뀌면 일시정지 → 사람이 [▶ 계속] 을 눌러야 이어서 (같은 창·같은 화면에서만)
  var AUTO_COUNTS = [100, 300, 500, 1000], AUTO_MS = 50; // 0.05초마다 → 100번 5초 · 1000번 50초
  var auto = null, autoPick = 0; // auto: { key, screen, pos, n, done, timer, paused } · autoPick: 고른 횟수 (한 번 읽어 둠)
  /** 고른 횟수 (기억, 처음엔 100) */
  function autoN() {
    if (!autoPick) { try { autoPick = +localStorage.getItem('epAutoN'); } catch (e) { } if (AUTO_COUNTS.indexOf(autoPick) < 0) autoPick = 100; }
    return autoPick;
  }
  /** 보고 있는 화면 이름 (창 1 · 모니터 이름, 단추가 없으면 '') */
  function screenName(el) { var b = el && el.querySelector('.viewer-screens button[aria-pressed="true"]'); return b ? (b.textContent || '').trim() : ''; }
  function paneName(key) { var i = +String(key || '').split(':').pop(); return isFinite(i) ? '창 ' + (i + 1) : '그 창'; }
  function autoRender() {
    var st = !auto ? 'off' : auto.paused ? 'paused' : 'on', n = auto ? auto.n : autoN(), prog = auto ? auto.done + ' / ' + n : '';
    document.querySelectorAll('.ep-arow').forEach(function (row) {
      var s = row.querySelector('.macro-state'), sel = row.querySelector('select'), b = row.querySelector('button');
      s.textContent = st === 'off' ? '' : st === 'paused' ? '일시정지 ' + prog : prog; // 쉬는 중엔 [100번] 칸만 (줄이 길지 않게)
      s.classList.toggle('on', st === 'on'); s.classList.toggle('muted', st !== 'on');
      sel.hidden = st !== 'off'; if (+sel.value !== n) sel.value = String(n);
      b.textContent = st === 'on' ? '중지' : st === 'paused' ? '계속' : '시작'; b.classList.toggle('stop', st === 'on');
    });
    document.querySelectorAll('.ep-auto-pill').forEach(function (p) {
      p.hidden = st === 'off';
      p.classList.toggle('paused', st === 'paused');
      p.querySelector('.lbl').textContent = st === 'paused' ? '일시정지' : '오토 마우스';
      p.querySelector('b').textContent = prog;
      p.querySelector('.go').hidden = st !== 'paused';
    });
  }
  /** 도는 중 0.05초마다: 횟수 글자만 바꿈 (메뉴 줄·버튼은 상태가 바뀔 때만 다시 그림) */
  function autoProgress() {
    var t = auto.done + ' / ' + auto.n;
    document.querySelectorAll('.ep-arow .macro-state, .ep-auto-pill b').forEach(function (e) { e.textContent = t; });
  }
  /** 지금 이어서 누를 수 있는지: '' = 됨, 아니면 까닭 */
  function autoBlock() {
    var v = viewer();
    if (window.__epBg === true) return 'bg';
    if (!v || !v.control) return 'off';
    if (v.key !== auto.key) return 'key';
    if (v.el && v.el.hidden) return 'hidden';
    if (screenName(v.el) !== auto.screen) return 'screen';
    return '';
  }
  var AUTO_PAUSE = { bg: '앱을 나가 일시정지했습니다', off: '원격이 끊겨 일시정지했습니다', key: '다른 창 원격이라 일시정지했습니다', hidden: '원격 화면을 벗어나 일시정지했습니다', screen: '보는 화면이 바뀌어 일시정지했습니다' };
  function autoPause(why) {
    if (!auto || auto.paused) return;
    clearInterval(auto.timer); auto.timer = null; auto.paused = true;
    autoRender();
    if (why && why !== 'bg') toast('오토 마우스 ' + AUTO_PAUSE[why] + ' ([▶ 계속] 으로 이어서)');
  }
  function autoStop(msg) {
    if (!auto) return;
    clearInterval(auto.timer); auto = null;
    autoRender();
    if (msg) toast(msg);
  }
  function autoRun() {
    clearInterval(auto.timer);
    auto.paused = false;
    auto.timer = setInterval(function () {
      if (!auto || auto.paused) return;
      var why = autoBlock();
      if (why) { autoPause(why); return; }
      var v = viewer();
      if (v.channel && v.channel.readyState !== 'open') { autoPause('off'); return; } // 연결이 끊긴 동안 누른 걸로 세지 않음
      try {
        if (auto.pos) { // 기억한 자리로 옮긴 뒤 누름 (그사이 커서가 움직였어도)
          if (v.cursor) { v.cursor.x = auto.pos.x; v.cursor.y = auto.pos.y; }
          sendRaw({ t: 'move', x: auto.pos.x, y: auto.pos.y });
        }
        sendRaw({ t: 'click', b: 0 });
      } catch (e) { }
      auto.done++;
      if (auto.done >= auto.n) { autoStop('오토 마우스 끝 (' + auto.n + '번)'); return; }
      autoProgress();
    }, AUTO_MS);
    autoRender();
  }
  function autoStart() {
    if (auto || !canSend()) return;
    var v = viewer(), c = v.cursor;
    auto = {
      key: v.key, screen: screenName(v.el), n: autoN(), done: 0, timer: null, paused: false,
      pos: c && isFinite(c.x) && isFinite(c.y) ? { x: +(+c.x).toFixed(4), y: +(+c.y).toFixed(4) } : null
    };
    autoRun();
    toast('오토 마우스: 지금 마우스 자리를 ' + auto.n + '번 누릅니다');
  }
  /** [▶ 계속]: 시작한 창·화면에서만 */
  function autoResume() {
    if (!auto || !auto.paused) return false;
    var why = autoBlock();
    if (why === 'key') { toast(paneName(auto.key) + ' 원격에서 계속할 수 있습니다'); return false; }
    if (why === 'screen') { toast('[' + (auto.screen || '처음 화면') + '] 화면으로 바꾼 뒤 계속해 주세요'); return false; }
    if (why) { toast('원격 조작이 될 때 계속할 수 있습니다'); return false; }
    autoRun();
    toast('오토 마우스 계속 (' + auto.done + ' / ' + auto.n + ')');
    return true;
  }
  /** 영상 조작(클릭·드래그)으로 넘어가지 않게 막음 */
  function shield(el) {
    ['pointerdown', 'pointerup', 'pointermove', 'mousedown', 'touchstart'].forEach(function (t) {
      el.addEventListener(t, function (e) { e.stopPropagation(); if (t === 'pointerdown') e.preventDefault(); });
    });
  }
  function ensureAuto(viewerEl) {
    var mp = viewerEl.querySelector('.viewer-macro-panel'), made = false;
    if (mp && !mp.querySelector('.ep-arow')) {
      made = true;
      var row = document.createElement('div');
      row.className = 'ep-arow'; // 사이트 매크로 줄(.macro-row)과 따로 (사이트가 상태를 덮어쓰지 않게)
      row.innerHTML = '<span class="macro-name">오토 마우스</span><span class="macro-state muted"></span><select aria-label="누를 횟수">'
        + AUTO_COUNTS.map(function (c) { return '<option value="' + c + '">' + c + '번</option>'; }).join('') + '</select><button type="button" class="macro-toggle"></button>';
      var sel = row.querySelector('select');
      sel.addEventListener('click', function (e) { e.stopPropagation(); });
      sel.addEventListener('change', function (e) {
        e.stopPropagation();
        autoPick = +sel.value;
        try { localStorage.setItem('epAutoN', sel.value); } catch (er) { }
        autoRender();
      });
      row.querySelector('button').addEventListener('click', function (e) {
        e.stopPropagation(); // 사이트 매크로 처리로 넘기지 않음 (PC 에 모르는 명령이 가지 않게)
        if (auto && !auto.paused) { autoStop('오토 마우스 중지'); return; }
        if (auto ? !autoResume() : (autoStart(), !auto)) return;
        // 사이트 매크로처럼 누르면 메뉴를 닫음 (게임 화면이 보이게)
        mp.hidden = true;
        var mb = viewerEl.querySelector('.viewer-macro'); if (mb) mb.setAttribute('aria-pressed', 'false');
      });
      mp.appendChild(row);
    }
    var area = viewerEl.querySelector('.viewer-area');
    if (area && !area.querySelector('.ep-auto-pill')) {
      made = true;
      var p = document.createElement('div');
      p.className = 'ep-auto-pill'; p.hidden = true;
      p.innerHTML = '<span class="lbl">오토 마우스</span><b></b><button type="button" class="go" hidden>▶ 계속</button><button type="button" class="end">■ 중지</button>';
      shield(p);
      p.addEventListener('click', function (e) { e.stopPropagation(); });
      p.querySelector('.go').addEventListener('click', function () { autoResume(); });
      p.querySelector('.end').addEventListener('click', function () { autoStop('오토 마우스 중지'); });
      area.appendChild(p);
    }
    if (auto && !auto.paused) { var why = autoBlock(); if (why) autoPause(why); }
    if (made) autoRender(); // 새로 붙였을 때만 (0.5초마다 화면을 다시 쓰지 않게)
  }

  // ── 화면 꾹 누르기 → [붙여넣기], 또는 Ctrl+V: 폰에 복사한 글을 PC 에 키로 침 (사이트에는 글을 통째로 보내는 길이 없음) ──
  // 꾹 누르기 자체는 사이트가 그대로 처리함 (트랙패드 = 왼쪽 버튼 끌기 시작, 직접 터치 = 오른쪽 클릭). 움직이지 않고 더 누르고 있을 때만 단추가 뜸
  var PASTE_HOLD = 800, PASTE_SHOW = 5000, HOLD_MOVE = 10;
  var press1 = null, tip = null, tipTimer = null, pasting = null, byHold = false;
  /** 앱에 클립보드를 읽어 달라고 함 → 앱이 __epPaste 로 돌려줌. hold = 꾹 눌러 뜬 단추에서 */
  function askPaste(hold) {
    if (pasting) return;
    if (auto && !auto.paused) { hideTip(); toast('오토 마우스를 멈춘 뒤 붙여넣어 주세요'); return; } // 클릭이 섞여 엉뚱한 곳에 쳐지지 않게
    byHold = !!hold;
    try { console.log('__ep:paste'); } catch (e) { }
  }
  function hideTip() { clearTimeout(tipTimer); if (tip) { tip.remove(); tip = null; } }
  function showTip(area, x, y) {
    hideTip();
    var b = tip = document.createElement('button');
    b.type = 'button'; b.className = 'ep-paste'; b.textContent = '붙여넣기';
    shield(b);
    b.addEventListener('click', function (e) {
      e.stopPropagation();
      if (pasting) { pasteEnd('붙여넣기를 멈췄습니다'); return; }
      clearTimeout(tipTimer); tipTimer = setTimeout(hideTip, 3000);
      askPaste(true);
    });
    area.appendChild(b);
    // 손가락 위쪽(자리가 없으면 아래쪽), 영상 칸 밖으로 안 나가게
    var r = area.getBoundingClientRect(), w = b.offsetWidth, h = b.offsetHeight, top = y - r.top - h - 36;
    if (top < 8) top = y - r.top + 36;
    b.style.left = Math.round(Math.max(8, Math.min(x - r.left - w / 2, r.width - w - 8))) + 'px';
    b.style.top = Math.round(Math.max(8, Math.min(top, r.height - h - 8))) + 'px';
    tipTimer = setTimeout(hideTip, PASTE_SHOW);
  }
  document.addEventListener('pointerdown', function (e) {
    var t = e.target && e.target.closest ? e.target : null;
    if (t && t.closest('.ep-paste')) return;
    if (!pasting) hideTip();
    if (press1) { clearTimeout(press1.timer); press1 = null; }
    var v = viewer(), area = t && t.closest('.viewer-area');
    if (!area || pasting || !e.isPrimary || e.pointerType === 'mouse' || !v || !v.control || t.closest('button,.ep-auto-pill')) return;
    var p = press1 = { id: e.pointerId, x: e.clientX, y: e.clientY };
    p.timer = setTimeout(function () {
      if (press1 !== p || viewer() !== v || !v.control) return;
      showTip(area, p.x, p.y);
      try { navigator.vibrate && navigator.vibrate(15); } catch (x) { }
    }, PASTE_HOLD);
  }, true);
  document.addEventListener('pointermove', function (e) {
    if (!press1 || e.pointerId !== press1.id || Math.hypot(e.clientX - press1.x, e.clientY - press1.y) <= HOLD_MOVE) return;
    clearTimeout(press1.timer); press1 = null; hideTip(); // 끌기: 단추를 띄우지 않음 (떠 있으면 치움)
  }, true);
  ['pointerup', 'pointercancel'].forEach(function (t) {
    document.addEventListener(t, function (e) { if (press1 && e.pointerId === press1.id) { clearTimeout(press1.timer); press1 = null; } }, true);
  });

  // Ctrl+V (사이트 자판에서 Ctrl 을 켜고 V, 또는 폰에 연결한 진짜 자판): PC 에 Ctrl+V 를 보내지 않고 폰 클립보드를 붙여넣음.
  // PC 에 복사된 것은 Shift+Insert 로 (사이트 자판 Fn 쪽 ⇧ + Ins)
  document.addEventListener('pointerdown', function (e) {
    var b = e.target && e.target.closest && e.target.closest('.viewer-kbd button'), v = viewer();
    if (!b || b.dataset.key !== 'v' || !v || !v.control || !v.sticky || !v.sticky.has('Control') || v.sticky.size !== 1) return;
    e.preventDefault(); e.stopImmediatePropagation();
    try { navigator.vibrate && navigator.vibrate(8); } catch (x) { }
    releaseMods(v); // 켜 둔 Ctrl 을 먼저 뗌
    askPaste();
  }, true);
  window.addEventListener('keydown', function (e) {
    var v = viewer();
    if (e.code !== 'KeyV' || !e.ctrlKey || e.shiftKey || e.altKey || e.metaKey || !v || !v.control) return;
    if (e.target && e.target.closest && e.target.closest('input,textarea,select,[contenteditable="true"]')) return; // 사이트 입력칸에 치는 중
    e.preventDefault(); e.stopImmediatePropagation();
    if (e.repeat) return;
    sendRaw({ t: 'key', k: 'Control', down: false }); // 사이트가 이미 PC 에 누른 Ctrl 을 뗌
    askPaste();
  }, true);

  /** 앱이 읽은 클립보드 글 (null = 복사한 글이 없음) */
  window.__epPaste = function (text) {
    if (pasting) return;
    var v = viewer();
    if (!v || !canSend()) { hideTip(); return; }
    var c = cleanPaste(text);
    if (!c.text) { hideTip(); toast(text ? 'PC 로 칠 수 있는 글자가 없습니다' : '폰에 복사해 둔 글이 없습니다'); return; }
    var ko = Array.from(c.text).some(isHangul), p = pasting = { eng: false, watch: null };
    clearTimeout(tipTimer);
    var area = v.el && v.el.querySelector('.viewer-area'); // Ctrl+V 로 했으면 멈춤 단추를 영상 위쪽 가운데에
    if (!tip && area) { var ar = area.getBoundingClientRect(); showTip(area, ar.left + ar.width / 2, ar.top); clearTimeout(tipTimer); }
    if (tip) { // 글자가 길어진 만큼 왼쪽으로 옮겨 가운데를 유지 (영상 칸 밖으로 안 나가게)
      var w0 = tip.offsetWidth; tip.textContent = '붙여넣는 중… ■ 중지';
      var max = tip.parentNode.clientWidth - tip.offsetWidth - 8;
      tip.style.left = Math.round(Math.max(8, Math.min(parseFloat(tip.style.left) - (tip.offsetWidth - w0) / 2, max))) + 'px';
    }
    // 직접 터치: 꾹 누르기가 오른쪽 클릭이라 PC 에 메뉴가 떠 있을 수 있음 → 왼쪽 클릭으로 닫고 침
    if (byHold && v.touchMode === 'direct') { enqueue({ t: 'click', b: 0 }); enqueue({ wait: 200 }); }
    var flip = function (eng) { // PC 한/영을 바꿈 (끝나면 처음 상태로 되돌림)
      enqueue({ wait: 60 }); enqueue({ t: 'key', k: 'HangulMode' }); enqueue({ fn: function () { p.eng = eng; } }); enqueue({ wait: 60 });
    };
    var eng = false;
    Array.from(c.text).forEach(function (ch) {
      var letter = /[A-Za-z]/.test(ch);
      if (letter && !ko) { altChar(ch.charCodeAt(0)); return; } // 한글이 없는 글: 한/영 상태와 상관없이 나오는 Alt 코드로
      if (letter && !eng) { flip(true); eng = true; } else if (eng && isHangul(ch)) { flip(false); eng = false; } // 섞인 글: PC 가 한글 상태라고 보고 영문만 바꿔 침
      toKeys(ch).forEach(function (k) { tap(k.k, k.shift); });
    });
    if (eng) flip(false);
    var note = c.cut ? ' (길어서 앞 ' + PASTE_MAX + '자만)' : c.skip ? ' (못 치는 글자 ' + c.skip + '개 뺌)' : ko ? ' (영어로 나오면 PC 한/영을 바꾸고 다시)' : '';
    enqueue({ fn: function () { pasteEnd('붙여넣었습니다' + note, true); } });
    p.watch = setInterval(function () { if (pasting === p && !busy && !queue.length) pasteEnd('연결이 끊겨 붙여넣기를 멈췄습니다'); }, 500);
  };
  /** 붙여넣기 끝 (done = 다 침). 도중에 멈추면 남은 글자를 버리고 눌린 키를 떼고 바꿔 둔 한/영을 되돌림 */
  function pasteEnd(msg, done) {
    var p = pasting; if (!p) return;
    pasting = null; clearInterval(p.watch); hideTip();
    if (!done) { queue = []; releaseHeld(); if (p.eng) { try { sendRaw({ t: 'key', k: 'HangulMode' }); } catch (e) { } } }
    if (msg) toast(msg);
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
        pressing.push(t);
        t.timer = setTimeout(function () { if (t.dead) return; t.done = true; togglePcHangul(); try { navigator.vibrate && navigator.vibrate(30); } catch (x) { } }, LONG);
        return; // 짧게 눌렀는지는 손을 뗄 때 판단
      }
      press(k);
      pressing.push(t);
      if (k === '⌫') t.timer = setTimeout(function () {
        if (t.dead) return;
        t.rep = setInterval(function () {
          if (t.dead || !t.b.isConnected || !viewer()) { clearInterval(t.rep); t.dead = true; return; } // 원격 화면이 사라짐: 손을 뗀 것과 같음
          press('⌫');
        }, REPEAT_EVERY);
      }, REPEAT_DELAY);
    });
    var end = function (e, cancelled) {
      var t = touches[e.pointerId]; if (!t) return;
      delete touches[e.pointerId];
      pressing = pressing.filter(function (x) { return x !== t; });
      clearTimeout(t.timer); clearInterval(t.rep);
      if (t.dead) { t.b.classList.remove('down'); return; } // 이미 멈춘 누름 (원격이 닫히는 사이 등)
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
  var ORIENT = ['auto', 'port', 'land'], ORIENT_TEXT = { auto: '↻ 자동', port: '▯ 세로', land: '▭ 가로' }, ORIENT_SHORT = { auto: '자동', port: '세로', land: '가로' };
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
        btn.textContent = ORIENT_SHORT[m];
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
    btn.type = 'button'; btn.className = 'ep-rot'; btn.title = '화면 방향'; btn.setAttribute('aria-label', '화면 방향');
    var m = orientMode();
    btn.textContent = ORIENT_SHORT[m];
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

  // 원격을 끄거나(끝내기·페이지 닫힘) 앱을 홈으로 내리면 눌려 있던 키를 무조건 모두 풂 (PC 에 Ctrl·Alt·Shift 등이 눌린 채 남지 않게)
  document.addEventListener('pointerdown', function (e) {
    var b = e.target && e.target.closest && e.target.closest('.viewer-kbd button'), k = b && b.dataset.key;
    if (k && !NOT_KEYS[k]) { siteHeld[k] = 1; persistHeld(); }
  }, true);
  ['pointerup', 'pointercancel'].forEach(function (t) {
    document.addEventListener(t, function (e) {
      var b = e.target && e.target.closest && e.target.closest('.viewer-kbd button'), k = b && b.dataset.key;
      if (k) delete siteHeld[k]; else if (t === 'pointercancel') siteHeld = {};
      setTimeout(persistHeld, 60); // 사이트가 뗌·조합 키 풂을 보낸 뒤
    }, true);
  });
  /** 원격이 끝나는 순간 눌려 있던 키 (이 자판·사이트 자판·켜 둔 조합 키) → 기억 (끊겨서 못 뗐을 때 다음 원격 시작 때 뗌) */
  function rememberHeld() {
    var v = viewer(), ks = Object.keys(held).concat(Object.keys(stuck), Object.keys(siteHeld));
    try { if (v && v.sticky) v.sticky.forEach(function (k) { ks.push(k); }); } catch (e) { }
    siteHeld = {};
    saveStuck(ks);
  }
  function releaseEverything() {
    queue = []; // 보내던 글자(채팅 버튼 등)는 멈춤
    stopPressing(); // 누르고 있던 천지인 키 (⌫ 반복 등)
    var v = viewer();
    if (!v) { saveStuck(Object.keys(held)); held = {}; return; } // 보낼 곳이 없음: 다음 원격 때 뗌
    releaseHeld(); // 이 자판(천지인·채팅 버튼)이 누른 키
    releaseMods(v); // 사이트 자판에서 켜 둔 Ctrl·Alt·Shift·윈도우 키
    try { v.releaseAll && v.releaseAll(); } catch (e) { } // 사이트 쪽: 누르고 있던 키·마우스 버튼까지
    siteHeld = {};
    setTimeout(persistHeld, 0);
  }
  function endAll() { pasteEnd(); hideTip(); rememberHeld(); autoStop(); releaseEverything(); } // 원격이 끝남: 오토 마우스도 멈춤

  // 사이트가 어떤 길로 원격을 닫든 (뒤로 가기·연결 끊김 처리·다른 기기 접속 등) 닫기 직전에 먼저 키를 모두 풂
  function wrapClose() {
    try {
      if (typeof viewerClose !== 'function' || viewerClose.__ep) return;
      var orig = viewerClose;
      var w = function () { try { endAll(); } catch (e) { } return orig.apply(this, arguments); };
      w.__ep = 1;
      window.viewerClose = w;
    } catch (e) { }
  }
  wrapClose();

  // 새로 원격(조작)을 시작하면: 지난번에 끊겨 PC 에 눌린 채 남았을 수 있는 키를 먼저 뗌
  // (Ctrl·Alt·Shift·윈도우 키 + 기억해 둔 키. 연결이 열리면 바로 한 번, 3초 뒤 한 번 더. 지금 누르고 있는 키는 건드리지 않음)
  var cleanFor = null;
  /** 지난번에 끊겨 PC 에 눌린 채 남았을 수 있는 키를 뗌 (Ctrl·Alt·Shift·윈도우 키 + 기억해 둔 키, 지금 누르고 있는 키는 건드리지 않음) */
  function sendCleanUps(v) {
    var o = {};
    [SAVE_KEY, HELD_NOW].forEach(function (name) { try { var x = JSON.parse(localStorage.getItem(name) || '{}'); Object.keys(x).forEach(function (k) { o[k] = 1; }); } catch (e) { } });
    Object.keys(MODS).forEach(function (k) { o[k] = 1; });
    Object.keys(o).forEach(function (k) {
      if (held[k] || siteHeld[k] || (v.sticky && v.sticky.has && v.sticky.has(k))) return;
      try { viewerSend(v, { t: 'key', k: k, down: false }); } catch (e) { }
    });
  }
  // 새로 원격(조작)을 시작하면: 연결이 열린 걸 확인한 뒤(최대 30초) 먼저 남은 키를 뗌, 3초 뒤 한 번 더
  function cleanStart(v) {
    if (!v || !v.control || v === cleanFor) return;
    cleanFor = v;
    var tries = 0;
    (function wait() {
      if (viewer() !== v) return;
      var ch = v.channel, open = ch ? ch.readyState === 'open' : tries >= 3; // 사이트 구조가 다르면(채널 정보 없음) 1.5초 뒤
      if (!open) { if (tries++ < 60) setTimeout(wait, 500); return; } // 30초 안에 안 열리면 다음 원격 때
      sendCleanUps(v);
      setTimeout(function () {
        if (viewer() !== v) return;
        sendCleanUps(v);
        try { localStorage.removeItem(SAVE_KEY); } catch (e) { }
        persistHeld.last = null; persistHeld(); // 지난 기록을 지금 눌린 키로 바꿈
      }, 3000);
    })();
  }

  window.__epReleaseKeys = endAll; // 앱이 화면을 닫기 직전에 부름
  // 끝내기: 사이트가 연결을 닫기 전에(누르는 순간) 먼저 키를 풂
  ['pointerdown', 'click'].forEach(function (t) {
    document.addEventListener(t, function (e) {
      if (e.target && e.target.closest && e.target.closest('.viewer-close')) endAll();
    }, true);
  });
  window.addEventListener('pagehide', endAll);

  // ===== 세로 화면: 영상을 자판을 열었을 때 자리에 고정 (자판을 열고 닫아도 영상이 그대로) =====
  // 사이트 viewerLayout 은 남는 칸 가운데에 둠 → 자판이 닫혀 있어도 "자판 위 남는 칸" 가운데로 계산 (가로는 사이트 그대로)
  var portrait = window.matchMedia ? window.matchMedia('(orientation: portrait)') : null;
  var KB_DEFAULT = 244; // 자판을 한 번도 안 열었을 때 쓰는 높이 (사이트 자판 높이쯤)
  function openKbHeight(v) {
    var h = 0;
    v.el.querySelectorAll('.viewer-kbd, .ep-cji').forEach(function (k) {
      if (!k.hidden && k.offsetParent !== null && getComputedStyle(k).position !== 'absolute') h += k.offsetHeight;
    });
    return h;
  }
  function savedKb() { try { var n = +localStorage.getItem('epKbH'); return n > 80 && n < 700 ? n : KB_DEFAULT; } catch (e) { return KB_DEFAULT; } }
  function layoutTop(v) {
    var area = v.el.querySelector('.viewer-area'), stage = v.el.querySelector('.viewer-stage'), video = v.el.querySelector('video');
    var aw = area.clientWidth, ah = area.clientHeight;
    var kb = openKbHeight(v);
    if (kb > 0) { try { localStorage.setItem('epKbH', String(Math.round(kb))); } catch (e) { } }
    var full = ah + kb, room = Math.max(60, full - (kb || savedKb())); // 자판 위 남는 칸
    var vw = video.videoWidth || 16, vh = video.videoHeight || 9;
    var fit = Math.min(aw / vw, room / vh), bw = vw * fit, bh = vh * fit;
    var top = Math.max(0, (room - bh) / 2);
    v.base = { w: bw, h: bh, left: (aw - bw) / 2, top: top };
    var z = v.zoom; z.s = Math.min(4, Math.max(1, z.s));
    var w = bw * z.s, h = bh * z.s;
    if (w <= aw) z.x = (aw - w) / 2 - v.base.left; else z.x = Math.min(-v.base.left, Math.max(aw - w - v.base.left, z.x));
    if (h <= ah) z.y = Math.min(0, ah - top - h); // 확대 안 함: 자리 그대로 (칸이 모자라면 위로만)
    else z.y = Math.min(-top, Math.max(ah - h - top, z.y));
    stage.style.width = bw + 'px'; stage.style.height = bh + 'px';
    stage.style.left = v.base.left + 'px'; stage.style.top = top + 'px';
    stage.style.transform = 'translate(' + z.x + 'px, ' + z.y + 'px) scale(' + z.s + ')';
    stage.style.setProperty('--inv', String(1 / z.s));
  }
  function patchLayout() {
    if (typeof window.viewerLayout !== 'function' || window.viewerLayout.__ep) return;
    var orig = window.viewerLayout;
    var wrapped = function (v) {
      if (portrait && portrait.matches && v && v.el && v.zoom) { try { return layoutTop(v); } catch (e) { } }
      return orig.apply(this, arguments);
    };
    wrapped.__ep = 1;
    try { window.viewerLayout = wrapped; } catch (e) { }
  }
  patchLayout();

  // ===== 화질 자동 조절 (앱이 __epNet·__epBg 를 알려 줌) =====
  // 백그라운드(원격 켠 채 홈으로) = 저화질 30fps, 모바일 데이터 = [화질] 창의 "모바일 데이터일 때" 값 (처음엔 일반화질 30fps).
  // 사이트에 저장된 화질(와이파이)은 그대로 두고 PC 로 보내는 값만 바꿈
  var Q_NAME = { best: '최고화질', high: '고화질', normal: '일반화질', low: '저화질' };
  function cellFps60() { try { return localStorage.getItem('epCellFps60') === '1'; } catch (e) { return false; } }
  function cellQuality() { try { var q = localStorage.getItem('epCellQuality'); return Q_NAME[q] ? q : 'normal'; } catch (e) { return 'normal'; } }
  function wantedQuality(v) {
    var q = v.quality || 'normal', fps = v.fps60 ? 60 : 30;
    if (window.__epBg === true) return { q: 'low', fps: 30, why: 'bg' };
    if (window.__epNet === 'cell') {
      var cq = cellQuality(), cf = cellFps60() ? 60 : 30;
      if (cq !== q || cf !== fps) return { q: cq, fps: cf, why: 'cell' };
    }
    return { q: q, fps: fps, why: '' };
  }
  /** [⋯] → [화질] 창: 맨 위에 "와이파이", 아래에 "모바일 데이터일 때" 칸을 붙임 */
  function ensureCellQuality(viewerEl) {
    var box = viewerEl.querySelector('.viewer-quality .viewer-dialog-box');
    if (!box) return;
    var sec = box.querySelector('.ep-cellq');
    if (!sec) {
      var first = box.querySelector('label');
      if (first) { var h = document.createElement('div'); h.className = 'ep-qhead'; h.textContent = '와이파이'; box.insertBefore(h, first); }
      sec = document.createElement('div');
      sec.className = 'ep-cellq';
      var html = '<div class="ep-qhead">모바일 데이터일 때</div>';
      ['best', 'high', 'normal', 'low'].forEach(function (q) {
        html += '<label><input type="radio" name="epCellQ" value="' + q + '"> ' + Q_NAME[q] + '</label>';
      });
      html += '<label><input type="checkbox" name="epCellFps60"> 60fps</label>';
      sec.innerHTML = html;
      var desc = box.querySelector('.viewer-dialog-desc');
      box.insertBefore(sec, desc || null);
      sec.addEventListener('change', function (e) {
        if (e.target.name === 'epCellQ') { try { localStorage.setItem('epCellQuality', e.target.value); } catch (er) { } }
        else if (e.target.name === 'epCellFps60') { try { localStorage.setItem('epCellFps60', e.target.checked ? '1' : '0'); } catch (er) { } }
        else return;
        window.__epQ();
      });
    }
    if (box.parentNode && box.parentNode.hidden) return; // 창이 닫혀 있으면 맞출 필요 없음
    var cq = cellQuality();
    sec.querySelectorAll('input[name="epCellQ"]').forEach(function (r) { if (r.checked !== (r.value === cq)) r.checked = r.value === cq; });
    var f60 = sec.querySelector('input[name="epCellFps60"]'), cf = cellFps60();
    if (f60 && f60.checked !== cf) f60.checked = cf;
  }
  function patchQuality() {
    if (typeof window.viewerSendQuality !== 'function' || window.viewerSendQuality.__ep) return;
    var orig = window.viewerSendQuality;
    var wrapped = function (v) {
      try {
        var w = wantedQuality(v);
        if (w.why && v && v.channel && v.channel.readyState === 'open') {
          v.channel.send(JSON.stringify({ t: 'quality', q: w.q, fps: w.fps }));
          v.__epQSent = w.q + '|' + w.fps;
          return;
        }
      } catch (e) { }
      if (v) v.__epQSent = (v.quality || 'normal') + '|' + (v.fps60 ? 60 : 30);
      return orig.apply(this, arguments);
    };
    wrapped.__ep = 1;
    try { window.viewerSendQuality = wrapped; } catch (e) { }
  }
  /** 상태가 바뀌었으면 다시 보냄 (앱이 망·백그라운드가 바뀔 때 부름, 0.5초 고리에서도 확인) */
  /** 원격을 켠 채 홈으로 나가 있는 동안: 사이트의 연결 정보 갱신(1초)과 영상 그리기를 멈춤, 돌아오면 다시 */
  function syncBg(v) {
    var bg = window.__epBg === true, vid = v.el && v.el.querySelector('video');
    if (bg && !v.__epPaused) {
      v.__epPaused = true;
      autoPause('bg'); // 오토 마우스는 일시정지 (돌아와서 [▶ 계속])
      releaseEverything(); // 홈으로 나가면 손을 뗀 것과 같음 (누른 채 나가 뗌이 안 간 키 포함)
      if (v.statsTimer) { clearInterval(v.statsTimer); v.statsTimer = null; }
      try { if (vid) vid.pause(); } catch (e) { }
    } else if (!bg && v.__epPaused) {
      v.__epPaused = false;
      if (!v.statsTimer && typeof viewerStats === 'function') v.statsTimer = setInterval(function () { viewerStats(v); }, 1000); // 닫을 때 사이트가 이 번호로 정리
      try { if (vid) { var pr = vid.play(); if (pr && pr.catch) pr.catch(function () { }); } } catch (e) { }
    }
  }
  window.__epQ = function () {
    patchQuality();
    var v = viewer();
    if (v && v.el) syncBg(v);
    if (!v || !v.channel || v.channel.readyState !== 'open' || typeof window.viewerSendQuality !== 'function') return;
    var w = wantedQuality(v), key = w.q + '|' + w.fps;
    if (v.__epQSent !== key) window.viewerSendQuality(v);
    // 망이 바뀌면 알림 (모바일 ↔ 와이파이 둘 다). 안 보는 동안(백그라운드) 바뀌었으면 돌아왔을 때 알림
    var netNow = window.__epNet;
    if (netNow && window.__epBg !== true && v.__epNetShown !== netNow) {
      if (v.__epNetShown !== undefined || netNow === 'cell')
        toast((netNow === 'cell' ? '모바일 데이터: ' : '와이파이: ') + Q_NAME[w.q] + ' ' + w.fps + 'fps');
      v.__epNetShown = netNow;
    }
  };
  patchQuality();

  // ===== 원격 화면이 덮고 있는 동안 뒤의 상태 화면 다시 그리기(1초마다)를 건너뜀 =====
  // 사이트 renderStatus 는 1초마다 불리고 그 안에서 기기 카드마다 renderDevice 를 부름 → 그것만 건너뜀. 원격을 닫으면 다음 1초에 다시 그림
  function remoteCovering() {
    try { return typeof remoteViewer !== 'undefined' && !!remoteViewer && !!remoteViewer.el && !remoteViewer.el.hidden; } catch (e) { return false; }
  }
  function patchRender() {
    if (typeof window.renderDevice !== 'function' || window.renderDevice.__ep) return;
    var orig = window.renderDevice;
    var wrapped = function () { if (remoteCovering()) return; return orig.apply(this, arguments); };
    wrapped.__ep = 1;
    try { window.renderDevice = wrapped; } catch (e) { }
  }

  // ===== 상태 화면: epicro 가 모두 끊겼으면 [백업 원격 열기] 안내 (크롬 원격 데스크톱으로 PC 를 직접 봄) =====
  // 사이트 값: devices(기기 목록), liveAt(마지막 소식), 20초 넘게 소식이 없으면 끊김으로 봄 (사이트와 같은 기준)
  function epicroAllOffline() {
    try {
      if (typeof devices === 'undefined' || typeof loggedIn === 'undefined' || !loggedIn || !devices.size) return false;
      var any = false;
      devices.forEach(function (e) { if (e && e.live && Date.now() - e.liveAt < 20000) any = true; });
      return !any;
    } catch (e) { return false; }
  }
  function watchOffline() {
    var list = document.getElementById('devices');
    if (!list) return;
    var box = document.getElementById('epOffline');
    var show = epicroAllOffline();
    if (!show) { if (box) box.hidden = true; return; }
    if (!box) {
      box = document.createElement('div');
      box.id = 'epOffline';
      box.innerHTML = '<span><b>epicro 연결 끊김</b><br><small>PC 의 epicro 가 꺼졌거나 인터넷이 끊겼을 수 있습니다</small></span><button type="button">백업 원격 열기</button>';
      box.querySelector('button').addEventListener('click', function () { try { console.log('__ep:crd'); } catch (e) { } });
      list.parentNode.insertBefore(box, list);
    }
    box.hidden = false;
  }
  // 원격 화면을 보는 중이거나 홈에 나가 있으면 확인 안 함 (안내는 상태 화면에만 있음)
  setInterval(function () {
    if (window.__epBg === true || document.querySelector('.viewer')) return;
    watchOffline();
  }, 3000);

  // 사이트 원격 화면이 바뀌었는지: 이 앱이 빌려 쓰는 사이트 기능이 그대로 있는지 원격마다 한 번 확인해 앱에 알림
  // (빠진 게 있으면 앱이 "사이트가 바뀌어 일부 기능이 안 될 수 있어요"를 한 번 띄움. 다 있으면 빈 값을 보내 기억을 지움)
  var siteCheckedFor = null;
  function checkSite(v) {
    if (!v || !v.control || siteCheckedFor === v) return;
    siteCheckedFor = v;
    var miss = [];
    if (typeof viewerClose !== 'function') miss.push('원격 끄기');
    if (typeof viewerSend !== 'function') miss.push('키 보내기');
    if (!('channel' in v)) miss.push('연결 확인');
    if (typeof Set === 'undefined' || !(v.sticky instanceof Set) || typeof v.kbdBuild !== 'function') miss.push('사이트 자판');
    if (typeof v.releaseAll !== 'function') miss.push('키 모두 떼기');
    if (!document.querySelector('.viewer .viewer-close')) miss.push('끝내기 단추');
    if (!document.querySelector('.viewer-kbd')) miss.push('자판 화면');
    try { console.log('__ep:site:' + miss.join(',')); } catch (e) { }
  }

  // 원격이 열리고 닫히거나 매크로 상태가 바뀌면 앱에 바로 알림 → 앱이 원격 상태를 다시 확인 (앱은 따로 15초마다 예비 확인)
  var lastRs = null;
  function remoteSignal(el) {
    var v = viewer(), s = (el ? '1' : '0') + (v ? 'v' : '');
    wrapClose(); // 사이트가 닫기 함수를 새로 만들었으면 다시 감쌈
    cleanStart(v);
    checkSite(v);
    if (v && v.control) { var m = v.macro || {}; s += '|' + (v.key || '') + (m.boss ? 'b' : '') + (m.belt ? 'l' : '') + (m.war3 === false ? '' : 'w'); }
    if (s === lastRs) return;
    lastRs = s;
    try { console.log('__ep:rs'); } catch (e) { }
  }

  // 원격 화면이 열리면 붙이고, 조작이 허용될 때만 [천지인] 버튼을 보임
  setInterval(function () {
    var el = document.querySelector('.viewer');
    remoteSignal(el); // 홈에 나가 원격 중일 때도 (매크로 알림을 맞추려고)
    if (window.__epBg === true) return; // 홈에 나가 있는 동안은 쉼 (돌아오면 앱이 __epQ 로 깨움)
    if (!el) return;
    patchLayout(); patchRender(); ensurePanel(el); ensureButton(el); ensureOrientButton(el); ensureChatOverlay(el); ensureAuto(el); watchSiteKb(el);
    try { ensureCellQuality(el); window.__epQ(); } catch (e) { }
    // 그 밖의 경로로 사이트 자판이 열려도 천지인은 닫음
    var site = el.querySelector('.viewer-kbd');
    if (site && !site.hidden && panel && !panel.hidden) closePanel(el);
    var v = viewer(), btn = el.querySelector('.ep-btn');
    if (btn) btn.hidden = !(v && v.control);
    if (panel && !panel.hidden && !(v && v.control)) { panel.hidden = true; el.classList.remove('ep-side'); if (btn) btn.setAttribute('aria-pressed', 'false'); relayout(); }
  }, 500);
})();
