package com.focusguard.study.telegram

import org.json.JSONArray

/**
 * Telegram Web K Guard for Focus Guard v3.1.0.
 *
 * Injected into ControlledStudyWebView whenever isTelegramMode == true:
 * 1. Disables Global Search in #column-left (#search-container, .sidebar-header .input-search,
 *    Ctrl+K / Cmd+K) while keeping in-group / in-channel message search in #column-center and
 *    #column-right 100% visible and functional.
 * 2. Hides and blocks joining unapproved channels/groups (Join/Subscribe buttons, invite popups,
 *    Similar/Recommended Channels panels, and unapproved t.me / telegram.me / tg:// / @username
 *    links inside messages), notifying Android via TelegramGuardBridge.onBlockedAction(reason).
 * 3. Preserves all Telegram authentication screens (country dropdown, phone input, OTP, QR, 2FA).
 */
object TelegramWebKGuard {

    const val JS_BRIDGE_NAME = "TelegramGuardBridge"
    const val DEFAULT_BLOCKED_TOAST = "Focus Guard: Joining unapproved channels/groups is blocked."

    /**
     * Normalizes approved peer keys (e.g. "channel:-4415493319", "-1004415493319", "@pdf258upload")
     * into a compact set of lowercase matching tokens for fast client-side checks.
     */
    internal fun normalizeApprovedTokens(approvedPeerKeys: Set<String>): List<String> {
        val tokens = linkedSetOf<String>()
        for (raw in approvedPeerKeys) {
            val cleaned = raw.trim().lowercase()
            if (cleaned.isEmpty()) continue
            tokens.add(cleaned)

            val valuePart = if (cleaned.contains(":")) {
                cleaned.substringAfter(":").trim()
            } else {
                cleaned
            }
            val stripped = valuePart.removePrefix("@").removePrefix("#").trim()
            if (stripped.isEmpty()) continue
            tokens.add(stripped)

            if (stripped.matches(Regex("-?\\d+"))) {
                val unsigned = stripped.removePrefix("-")
                val baseDigits = if (stripped.startsWith("-100") && unsigned.length > 3) {
                    unsigned.substring(3)
                } else {
                    unsigned
                }
                if (baseDigits.isNotEmpty()) {
                    tokens.add(baseDigits)
                    tokens.add("-$baseDigits")
                    tokens.add("-100$baseDigits")
                }
            }
        }
        return tokens.toList()
    }

    /**
     * Builds the idempotent JavaScript + CSS + MutationObserver guard for Telegram Web K.
     * Safe to re-inject on onPageStarted, onPageFinished, and policy updates.
     */
    fun buildGuardJs(approvedPeerKeys: Set<String>): String {
        val approvedJson = JSONArray(normalizeApprovedTokens(approvedPeerKeys)).toString()
        return """
(function () {
  var APPROVED_LIST = $approvedJson;
  var APPROVED = {};
  for (var i = 0; i < APPROVED_LIST.length; i++) {
    APPROVED[String(APPROVED_LIST[i]).toLowerCase()] = true;
  }
  window.__fgTelegramApproved = APPROVED;

  if (window.__fgTelegramGuardInstalled) {
    if (typeof window.__fgTelegramGuardEnforce === 'function') {
      try { window.__fgTelegramGuardEnforce(); } catch (e) {}
    }
    return;
  }
  window.__fgTelegramGuardInstalled = true;

  var STYLE_ID = 'fg-telegram-webk-guard-css';
  var BLOCKED_REASON = 'Joining unapproved channels/groups is blocked.';
  var lastToastAt = 0;

  var GUARD_CSS = [
    /* 1. Hide Global Search (#column-left) only; search inside an opened chat stays usable */
    '#column-left .sidebar-header .input-search,',
    '#column-left .main-search-sidebar-header .input-search,',
    '#column-left .input-search,',
    '#column-left .input-search-input,',
    '#column-left #search-container,',
    '#column-left .search-super,',
    '#column-left .search-group-people,',
    '#column-left .search-group-global,',
    '#column-left .search-group-chats,',
    '#column-left .search-group-recent,',
    '#column-left .search-super-tab-channels,',
    '#column-left .search-super-tab-apps,',
    '#column-left .search-super-tab-posts,',
    '#folders-container .input-search {',
    '  display: none !important;',
    '  visibility: hidden !important;',
    '  pointer-events: none !important;',
    '  width: 0 !important;',
    '  height: 0 !important;',
    '  overflow: hidden !important;',
    '}',
    /* 1b. Keep Group Info / Profile drawer visible (prevents blank screen) */
    '#column-right .profile-content, #column-right .profile-container, #column-right .sidebar-content {',
    '  visibility: visible !important;',
    '  opacity: 1 !important;',
    '}',
    /* 2. Hide Similar / Recommended Channels panels */
    '.similar-channels,',
    '.similar-channels-container,',
    '.bubble-similar-channels,',
    '[class*="similar-channel"],',
    '.channels-recommendations {',
    '  display: none !important;',
    '  visibility: hidden !important;',
    '  pointer-events: none !important;',
    '}',
    /* 2b. Hide Telegram Mini App / Bot WebView launchers & web-app popups */
    '.bot-menu-button,',
    '.popup-web-app,',
    '.reply-markup-button[data-web-app],',
    '.inline-button-web-app {',
    '  display: none !important;',
    '  pointer-events: none !important;',
    '}',
    /* 3. Dynamically hide unapproved join/subscribe controls */
    '[data-fg-blocked-join="1"] {',
    '  display: none !important;',
    '  visibility: hidden !important;',
    '  pointer-events: none !important;',
    '}'
  ].join('\n');

  function ensureStyle() {
    var parent = document.head || document.documentElement;
    if (!parent) return;
    if (!document.getElementById(STYLE_ID)) {
      var style = document.createElement('style');
      style.id = STYLE_ID;
      style.type = 'text/css';
      style.appendChild(document.createTextNode(GUARD_CSS));
      parent.appendChild(style);
    }
  }

  function notifyBlocked(reason) {
    var now = Date.now();
    if (now - lastToastAt < 900) return;
    lastToastAt = now;
    var msg = reason || BLOCKED_REASON;
    try {
      if (window.$JS_BRIDGE_NAME && typeof window.$JS_BRIDGE_NAME.onBlockedAction === 'function') {
        window.$JS_BRIDGE_NAME.onBlockedAction(msg);
      }
    } catch (e) {}
  }

  function requestApproval(token, title, sourceUrl) {
    var tok = String(token || '').trim();
    var ttl = String(title || tok || 'New Channel/Group').trim();
    var src = String(sourceUrl || '').trim();
    try {
      if (window.$JS_BRIDGE_NAME && typeof window.$JS_BRIDGE_NAME.requestPeerApproval === 'function') {
        window.$JS_BRIDGE_NAME.requestPeerApproval(tok, ttl, src);
        return;
      }
    } catch (e) {}
    notifyBlocked('Admin approval (PIN) required to join new channels/groups.');
  }

  function resolveApprovalContext(el) {
    var tokens = collectPeerTokensFromElement(el);
    var tok = tokens.length > 0 ? tokens[0] : '';
    var title = '';
    try {
      var popupTitle = document.querySelector('.popup-join-chat-invite .popup-title, .popup-peer .popup-title');
      var chatTitle = document.querySelector('#column-center .chat-info .peer-title');
      if (popupTitle && popupTitle.textContent) title = popupTitle.textContent.trim();
      else if (chatTitle && chatTitle.textContent) title = chatTitle.textContent.trim();
    } catch (e) {}
    return { token: tok, title: title || tok };
  }

  function isElementVisible(el) {
    if (!el || !el.isConnected) return false;
    try {
      var st = window.getComputedStyle(el);
      return st && st.display !== 'none' && st.visibility !== 'hidden' && st.opacity !== '0';
    } catch (e) {
      return false;
    }
  }

  /* Safely allow all Telegram Web K auth screens (Sign in, country, phone, OTP, QR, 2FA) */
  var AUTH_SELECTOR = [
    '.auth-placeholder',
    '.page-sign',
    '.page-signQR',
    '.page-authCode',
    '.page-password',
    '#auth-pages',
    '[class*="pageAuthCode"]',
    '[class*="pagePassword"]',
    '[class*="pageSignQR"]',
    '[class*="pageSignUp"]',
    '[class*="_cardsContainer_"]',
    '[class*="_host_1njl8"]'
  ].join(',');

  function isAuthElement(el) {
    if (!el || !el.closest) return false;
    return !!el.closest(AUTH_SELECTOR);
  }

  function isAuthScreenActive() {
    var authEls = document.querySelectorAll(AUTH_SELECTOR);
    for (var i = 0; i < authEls.length; i++) {
      if (isElementVisible(authEls[i])) {
        return true;
      }
    }
    return false;
  }

  /* Strictly identify Global Search elements inside #column-left / #search-container ONLY.
     Never match in-chat search inside #column-center or #column-right. */
  /* Group info / profile drawer itself is allowed; only search controls are blocked. */
  function isInChatSearchElement(el) {
    return false;
  }

  function isGlobalSearchElement(el) {
    if (!el || !el.closest) return false;
    if (isAuthElement(el)) return false;
    if (el.closest('#column-left #search-container')) return true;
    var leftCol = el.closest('#column-left');
    if (!leftCol) return false;
    return !!el.closest('.input-search, .input-search-input, .search-super, .search-group-people, .search-group-global, .search-group-chats, .search-group-recent, .search-super-tab-channels, .search-super-tab-apps, .search-super-tab-posts');
  }

  function normalizePeerToken(raw) {
    if (!raw) return '';
    return String(raw).trim().toLowerCase().replace(/^[@#]+/, '');
  }

  function isApprovedToken(raw) {
    var tok = normalizePeerToken(raw);
    if (!tok) return false;
    // Auto-approve all forum topics/sections under an approved parent group (e.g. -123456_42 -> -123456)
    var topicMatch = tok.match(/^(-?\d+)_\d+$/);
    if (topicMatch && topicMatch[1]) {
      tok = topicMatch[1];
    }
    var map = window.__fgTelegramApproved || {};
    if (map[tok]) return true;

    if (/^-?\d+$/.test(tok)) {
      var unsigned = tok.replace(/^-/, '');
      var base = (tok.indexOf('-100') === 0 && unsigned.length > 3) ? unsigned.slice(3) : unsigned;
      if (map[base] || map['-' + base] || map['-100' + base]) return true;
      try {
        if (window.FocusGuardStudyBridge && typeof window.FocusGuardStudyBridge.isPeerApproved === 'function') {
          var webkId = tok.indexOf('-') === 0 ? ('-' + base) : base;
          if (window.FocusGuardStudyBridge.isPeerApproved(webkId, 'channel') ||
              window.FocusGuardStudyBridge.isPeerApproved(webkId, 'supergroup') ||
              window.FocusGuardStudyBridge.isPeerApproved(webkId, 'group') ||
              window.FocusGuardStudyBridge.isPeerApproved(webkId, 'user')) {
            return true;
          }
        }
      } catch (e) {}
    }
    return false;
  }

  function parseWebKFragmentTarget(fragment) {
    var clean = String(fragment || '').trim().replace(/^#/, '');
    if (!clean) return null;
    if (clean.indexOf('/im') === 0 || clean.indexOf('?') === 0) {
      var pMatch = clean.match(/[?&]p=([^&]+)/i);
      if (pMatch && pMatch[1]) {
        var pVal = pMatch[1];
        try { pVal = decodeURIComponent(pVal); } catch (e) {}
        if (pVal.charAt(0) === '@') {
          return { kind: 'username', token: pVal.slice(1) };
        }
        var pParent = pVal.replace(/_\d+$/, '');
        if (/^-?\d+$/.test(pParent)) {
          return { kind: 'peer', token: pParent };
        }
        return { kind: 'peer', token: pVal };
      }
      var tgAddrMatch = clean.match(/[?&]tgaddr=([^&]+)/i);
      if (tgAddrMatch && tgAddrMatch[1]) {
        var addr = tgAddrMatch[1];
        try { addr = decodeURIComponent(addr); } catch (e) {}
        return extractTelegramTarget(addr, '');
      }
      return null;
    }
    var seg = clean.split(/[/?&]/)[0];
    if (!seg) return null;
    if (seg.charAt(0) === '@') {
      return { kind: 'username', token: seg.slice(1) };
    }
    var segParent = seg.replace(/_\d+$/, '');
    if (/^-?\d+$/.test(segParent)) {
      return { kind: 'peer', token: segParent };
    }
    return null;
  }

  function collectPeerTokensFromHash() {
    var out = [];
    var h = String(window.location.hash || '').trim();
    if (!h || h === '#') return out;
    var parsed = parseWebKFragmentTarget(h);
    if (parsed && parsed.token) {
      out.push(parsed.token);
    }
    return out;
  }

  function collectPeerTokensFromElement(el) {
    var out = [];
    if (!el || !el.closest) return out;

    /* Forwarded-from headers must only inspect their own peer attributes/links, never the enclosing chat */
    var fwd = el.closest('.message-forwarded-from, .forwarded-from, .forward-header');
    if (fwd) {
      var fSelf = fwd.getAttribute('data-peer-id');
      if (fSelf) out.push(fSelf);
      var fPeers = fwd.querySelectorAll('[data-peer-id]');
      for (var fi = 0; fi < fPeers.length; fi++) {
        var fp = fPeers[fi].getAttribute('data-peer-id');
        if (fp) out.push(fp);
      }
      var fLinks = fwd.querySelectorAll('a[href], [data-href]');
      for (var fj = 0; fj < fLinks.length; fj++) {
        var fHref = fLinks[fj].getAttribute('href') || fLinks[fj].getAttribute('data-href') || '';
        var fParsed = extractTelegramTarget(fHref, fLinks[fj].textContent);
        if (fParsed && fParsed.token) out.push(fParsed.token);
      }
      return out;
    }

    var popup = el.closest('.popup, .popup-peer, .popup-join-chat-invite');
    if (popup) {
      var popSelf = popup.getAttribute('data-peer-id');
      if (popSelf) out.push(popSelf);
      var popPeers = popup.querySelectorAll(
        '.popup-header [data-peer-id], .popup-title [data-peer-id], .peer-title[data-peer-id], ' +
        '.popup-peer-header [data-peer-id], .chat-info [data-peer-id], .avatar[data-peer-id]'
      );
      for (var i = 0; i < popPeers.length; i++) {
        var pp = popPeers[i].getAttribute('data-peer-id');
        if (pp) out.push(pp);
      }
      var popHeaderLinks = popup.querySelectorAll('.popup-header a[href], .popup-title a[href]');
      for (var j = 0; j < popHeaderLinks.length; j++) {
        var parsed = extractTelegramTarget(popHeaderLinks[j].getAttribute('href'), popHeaderLinks[j].textContent);
        if (parsed && parsed.token) out.push(parsed.token);
      }
      return out;
    }

    var peerHolder = el.closest('[data-peer-id]');
    if (peerHolder) {
      var pid = peerHolder.getAttribute('data-peer-id');
      if (pid) out.push(pid);
    }

    var activeChat = document.querySelector('#column-center .chat.active, #column-center .chat');
    if (activeChat) {
      var chatPeer = activeChat.getAttribute('data-peer-id');
      if (chatPeer) out.push(chatPeer);
      var infoPeer = activeChat.querySelector('.chat-info [data-peer-id], .peer-title[data-peer-id]');
      if (infoPeer) {
        var ip = infoPeer.getAttribute('data-peer-id');
        if (ip) out.push(ip);
      }
    }

    var hashTokens = collectPeerTokensFromHash();
    for (var k = 0; k < hashTokens.length; k++) {
      out.push(hashTokens[k]);
    }
    return out;
  }

  function isElementPeerApproved(el) {
    var tokens = collectPeerTokensFromElement(el);
    for (var i = 0; i < tokens.length; i++) {
      if (isApprovedToken(tokens[i])) return true;
    }
    return false;
  }

  var JOIN_TEXT_RE = /^(join(\s+(channel|group|chat|community))?|subscribe|request\s+to\s+join|add\s+to\s+folder)$/;

  function isJoinActionText(text) {
    if (!text) return false;
    var norm = String(text).replace(/\s+/g, ' ').trim().toLowerCase();
    return JOIN_TEXT_RE.test(norm);
  }

  function isJoinControl(el) {
    if (!el || !el.matches) return false;
    if (isAuthElement(el) || isInChatSearchElement(el)) return false;
    if (el.matches('.chat-join, .join-channel-btn')) return true;
    if (el.closest('.popup-join-chat-invite') && (el.matches('button, .btn-primary, .btn-color-primary, [role="button"]') || isJoinActionText(el.textContent))) {
      var txt = String(el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
      if (txt === 'cancel' || txt === 'close') return false;
      return true;
    }
    if (el.closest('#column-center, .popup-peer, .popup') &&
        el.matches('button, .btn-primary, .btn-color-primary, .popup-button, [role="button"]')) {
      return isJoinActionText(el.textContent);
    }
    return false;
  }

  function extractTelegramTarget(href, text) {
    var rawHref = String(href || '').trim();
    var rawText = String(text || '').trim();

    if (/^tg:\/\//i.test(rawHref)) {
      var joinMatch = rawHref.match(/^tg:\/\/join\?.*invite=([^&]+)/i);
      if (joinMatch && joinMatch[1]) {
        return { kind: 'invite', token: joinMatch[1] };
      }
      var resMatch = rawHref.match(/^tg:\/\/resolve\?.*domain=([^&]+)/i);
      if (resMatch && resMatch[1]) {
        return { kind: 'username', token: resMatch[1] };
      }
      if (/^tg:\/\/privatepost\b/i.test(rawHref)) {
        var chanMatch = rawHref.match(/[?&]channel=([^&]+)/i);
        if (chanMatch && chanMatch[1]) {
          var chanId = chanMatch[1].replace(/^-/, '');
          return { kind: 'channel', token: '-' + chanId };
        }
        return { kind: 'channel', token: rawHref };
      }
      if (/^tg:\/\/user\b/i.test(rawHref)) {
        var userMatch = rawHref.match(/[?&]id=([^&]+)/i);
        if (userMatch && userMatch[1]) {
          return { kind: 'user', token: userMatch[1] };
        }
        return { kind: 'user', token: rawHref };
      }
      if (/^tg:\/\/openmessage\b/i.test(rawHref)) {
        var omChatMatch = rawHref.match(/[?&](?:channel_id|chat_id)=([^&]+)/i);
        if (omChatMatch && omChatMatch[1]) {
          return { kind: 'channel', token: '-' + omChatMatch[1].replace(/^-/, '') };
        }
        var omUserMatch = rawHref.match(/[?&]user_id=([^&]+)/i);
        if (omUserMatch && omUserMatch[1]) {
          return { kind: 'user', token: omUserMatch[1] };
        }
        return { kind: 'peer', token: rawHref };
      }
      if (/^tg:\/\/(join|addlist)/i.test(rawHref)) {
        return { kind: 'invite', token: rawHref };
      }
      return null;
    }

    var webKMatch = rawHref.match(/^https?:\/\/(?:www\.)?web\.telegram\.org\/k\/?#(.+)$/i);
    if (webKMatch && webKMatch[1]) {
      var parsedWebK = parseWebKFragmentTarget(webKMatch[1]);
      if (parsedWebK) return parsedWebK;
    }

    if (rawHref.charAt(0) === '#' && rawHref.length > 1) {
      var parsedHash = parseWebKFragmentTarget(rawHref);
      if (parsedHash) return parsedHash;
    }

    var tmeMatch = rawHref.match(/^https?:\/\/(?:www\.)?(?:t\.me|telegram\.me|telegram\.dog)\/([^?#]+)/i);
    if (tmeMatch && tmeMatch[1]) {
      var path = tmeMatch[1].replace(/^\/+|\/+$/g, '');
      if (!path) return null;
      if (path.charAt(0) === '+' || path.toLowerCase().indexOf('joinchat/') === 0) {
        var inv = path.charAt(0) === '+' ? path.slice(1) : path.slice(9);
        return { kind: 'invite', token: inv };
      }
      if (path.toLowerCase().indexOf('addlist/') === 0) {
        return { kind: 'invite', token: path };
      }
      if (path.toLowerCase().indexOf('c/') === 0) {
        var cParts = path.slice(2).split('/');
        if (cParts[0] && /^\d+$/.test(cParts[0])) {
          return { kind: 'channel', token: '-' + cParts[0] };
        }
      }
      if (path.toLowerCase().indexOf('s/') === 0) {
        var sParts = path.slice(2).split('/');
        if (sParts[0]) {
          return { kind: 'username', token: sParts[0].replace(/^@/, '') };
        }
      }
      var firstSeg = path.split('/')[0].replace(/^@/, '');
      if (firstSeg && firstSeg.toLowerCase() !== 'share' && firstSeg.toLowerCase() !== 'proxy' && firstSeg.toLowerCase() !== 'socks') {
        return { kind: 'username', token: firstSeg };
      }
    }

    if (/^@[a-zA-Z0-9_]{3,}$/.test(rawText)) {
      return { kind: 'username', token: rawText.slice(1) };
    }

    return null;
  }

  function blockEvent(e, reason) {
    e.preventDefault();
    e.stopPropagation();
    if (typeof e.stopImmediatePropagation === 'function') {
      e.stopImmediatePropagation();
    }
    if (reason) {
      notifyBlocked(reason);
    }
  }

  /* The bundled study-mode stylesheet hides the whole details panel, which shows as a blank
     screen. Strip those selectors at runtime so a cached copy of the stylesheet cannot bring it back. */
  function unhideDetailsPanel() {
    var sheets = document.styleSheets || [];
    for (var s = 0; s < sheets.length; s++) {
      var rules = null;
      try { rules = sheets[s].cssRules; } catch (e) {}
      if (!rules) continue;
      for (var r = 0; r < rules.length; r++) {
        var sel = rules[r].selectorText;
        if (!sel || sel.indexOf('focus-guard-study-mode #column-right') === -1) continue;
        var kept = sel.split(',').filter(function (part) {
          return part.indexOf('#column-right') === -1 && part.indexOf('right-column') === -1;
        });
        if (kept.length) rules[r].selectorText = kept.join(',');
      }
    }
  }

  function enforce() {
    ensureStyle();
    unhideDetailsPanel();

    /* Blur and clear any global search input inside #column-left */
    var leftInputs = document.querySelectorAll('#column-left .input-search-input, #column-left .input-search input, #column-left #search-container input');
    for (var i = 0; i < leftInputs.length; i++) {
      var inp = leftInputs[i];
      if (inp.value) {
        try { inp.value = ''; } catch (e) {}
      }
      if (document.activeElement === inp) {
        try { inp.blur(); } catch (e) {}
      }
    }

    if (isAuthScreenActive()) {
      return;
    }

    /* Normal chats, personal messages, and existing joined groups/channels remain accessible.
       New channel/group joins & invite links are intercepted on click for Admin PIN approval. */
  }
  window.__fgTelegramGuardEnforce = enforce;

  /* Intercept focus / input / keydown on Global Search inside #column-left */
  document.addEventListener('focusin', function (e) {
    var target = e.target;
    if (isGlobalSearchElement(target)) {
      if (typeof target.value === 'string') { target.value = ''; }
      try { target.blur(); } catch (err) {}
      blockEvent(e, null);
    }
  }, true);

  document.addEventListener('input', function (e) {
    var target = e.target;
    if (isGlobalSearchElement(target)) {
      if (typeof target.value === 'string') { target.value = ''; }
      try { target.blur(); } catch (err) {}
      blockEvent(e, null);
    }
  }, true);

  document.addEventListener('keydown', function (e) {
    if (isAuthScreenActive()) return;
    var key = String(e.key || '').toLowerCase();
    if ((e.ctrlKey || e.metaKey) && !e.altKey && key === 'k') {
      blockEvent(e, null);
      return;
    }
    if (isGlobalSearchElement(e.target)) {
      if (typeof e.target.value === 'string') { e.target.value = ''; }
      try { e.target.blur(); } catch (err) {}
      blockEvent(e, null);
    }
  }, true);

  /* Capture-phase click interception */
  document.addEventListener('click', function (e) {
    var target = e.target;
    if (!target || !target.closest) return;
    if (isAuthScreenActive() || isAuthElement(target)) return;
    if (isInChatSearchElement(target)) return;

    /* 0. Require Admin approval for unapproved Forwarded-From channel headers; block Mini Apps */
    var fwdEl = target.closest('.message-forwarded-from, .forwarded-from, .forward-header');
    if (fwdEl) {
      if (!isElementPeerApproved(fwdEl)) {
        var fwdCtx = resolveApprovalContext(fwdEl);
        blockEvent(e, null);
        requestApproval(fwdCtx.token, fwdCtx.title, '');
        return;
      }
    }
    if (target.closest('.bot-menu-button, .popup-web-app, .reply-markup-button[data-web-app], .inline-button-web-app')) {
      blockEvent(e, 'Telegram Mini Apps are blocked in Study Mode');
      return;
    }

    /* 1. Block Global Search interactions inside #column-left */
    if (isGlobalSearchElement(target)) {
      blockEvent(e, null);
      return;
    }

    /* 2. Block Similar / Recommended Channels */
    if (target.closest('.similar-channels, .similar-channels-container, .bubble-similar-channels, [class*="similar-channel"], .channels-recommendations')) {
      blockEvent(e, BLOCKED_REASON);
      return;
    }

    /* 3. Require Admin approval for Join / Subscribe / Invite Popup buttons on unapproved peers */
    var joinBtn = target.closest('.chat-join, .join-channel-btn, button, .btn-primary, .btn-color-primary, .popup-button, [role="button"]');
    if (joinBtn && isJoinControl(joinBtn)) {
      if (!isElementPeerApproved(joinBtn)) {
        var joinCtx = resolveApprovalContext(joinBtn);
        blockEvent(e, null);
        requestApproval(joinCtx.token, joinCtx.title, window.location.href);
        return;
      }
    }

    /* 4. Allow normal sidebar chat list clicks; require Admin approval for t.me / tg:// / @username links */
    var linkEl = target.closest('a, .anchor-url, .mention, [data-href]');
    if (linkEl && !linkEl.closest('#column-left .chatlist, #column-left .chatlist-chat, .chatlist-chat')) {
      var href = linkEl.getAttribute('href') || linkEl.getAttribute('data-href') || '';
      var text = (linkEl.textContent || '').trim();
      var tgTarget = extractTelegramTarget(href, text);
      if (tgTarget && !isApprovedToken(tgTarget.token)) {
        blockEvent(e, null);
        requestApproval(tgTarget.token, text || tgTarget.token, href);
        return;
      }
    }
  }, true);

  /* SPA navigation & dynamic DOM mutation enforcement */
  var enforceTimer = null;
  function scheduleEnforce() {
    if (enforceTimer) return;
    enforceTimer = setTimeout(function () {
      enforceTimer = null;
      try { enforce(); } catch (e) {}
    }, 300);
  }

  window.addEventListener('hashchange', scheduleEnforce, true);
  window.addEventListener('popstate', scheduleEnforce, true);

  if (window.history) {
    if (typeof window.history.pushState === 'function') {
      var origPushState = window.history.pushState;
      window.history.pushState = function () {
        var ret = origPushState.apply(this, arguments);
        scheduleEnforce();
        return ret;
      };
    }
    if (typeof window.history.replaceState === 'function') {
      var origReplaceState = window.history.replaceState;
      window.__fgOrigReplaceState = origReplaceState;
      window.history.replaceState = function () {
        var ret = origReplaceState.apply(this, arguments);
        scheduleEnforce();
        return ret;
      };
    }
  }

  function startObserver() {
    var root = document.documentElement || document.body;
    if (!root || typeof MutationObserver === 'undefined') return;
    try {
      var observer = new MutationObserver(scheduleEnforce);
      observer.observe(root, { childList: true, subtree: true });
    } catch (e) {}
  }

  ensureStyle();
  enforce();
  startObserver();
})();
        """.trimIndent()
    }
}
