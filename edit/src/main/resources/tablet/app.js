(function () {
  'use strict';

  var RETRY_SECONDS = [1, 2, 4, 8, 10];

  function $(id) { return document.getElementById(id); }

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) { e.className = cls; }
    if (text !== undefined) { e.textContent = text; }
    return e;
  }

  var state = { sessionId: null, items: [], selected: [], share: null };
  var ws = null;
  var retryIndex = 0;
  var retryTimer = null;
  var connecting = false;
  var cells = {};
  var viewerKey = null;
  var fullscreenTried = false;

  var screens = { pin: $('pin-screen'), gallery: $('gallery-screen') };
  var grid = $('grid');
  var emptyEl = $('empty');
  var banner = $('banner');
  var viewer = $('viewer');
  var overlay = $('overlay');
  var ovBody = $('ov-body');

  var nativeLazy = 'loading' in HTMLImageElement.prototype;
  var observer = null;
  if (!nativeLazy && 'IntersectionObserver' in window) {
    observer = new IntersectionObserver(function (entries) {
      for (var i = 0; i < entries.length; i++) {
        if (entries[i].isIntersecting) {
          var img = entries[i].target;
          observer.unobserve(img);
          if (img.getAttribute('data-src')) { img.src = img.getAttribute('data-src'); }
        }
      }
    }, { rootMargin: '600px' });
  }

  function show(name) {
    screens.pin.hidden = name !== 'pin';
    screens.gallery.hidden = name !== 'gallery';
    if (name !== 'gallery') {
      viewer.hidden = true;
      overlay.hidden = true;
    }
  }

  function tryFullscreen() {
    if (fullscreenTried) { return; }
    fullscreenTried = true;
    var d = document.documentElement;
    try {
      if (d.requestFullscreen) { d.requestFullscreen(); }
      else if (d.webkitRequestFullscreen) { d.webkitRequestFullscreen(); }
    } catch (e) { /* bỏ qua */ }
  }
  document.addEventListener('click', tryFullscreen);
  document.addEventListener('touchend', tryFullscreen);

  // ---- Kết nối ----

  function setBanner(on) { banner.hidden = !on; }

  function gotoPin(message) {
    closeSocket();
    setBanner(false);
    show('pin');
    var err = $('pin-error');
    if (message) { err.textContent = message; err.hidden = false; } else { err.hidden = true; }
    $('pin-input').value = '';
  }

  function closeSocket() {
    if (retryTimer) { clearTimeout(retryTimer); retryTimer = null; }
    if (ws) {
      var old = ws;
      ws = null;
      old.onclose = null;
      old.onerror = null;
      old.onmessage = null;
      try { old.close(); } catch (e) { /* bỏ qua */ }
    }
  }

  function scheduleRetry() {
    if (retryTimer) { return; }
    setBanner(true);
    var secs = RETRY_SECONDS[Math.min(retryIndex, RETRY_SECONDS.length - 1)];
    retryIndex++;
    retryTimer = setTimeout(function () {
      retryTimer = null;
      boot();
    }, secs * 1000);
  }

  function boot() {
    if (connecting) { return; }
    connecting = true;
    fetch('/api/me', { credentials: 'same-origin', cache: 'no-store' }).then(function (r) {
      connecting = false;
      if (r.status === 401) { gotoPin(null); return; }
      if (r.status === 200) { connect(); return; }
      scheduleRetry();
    }, function () {
      connecting = false;
      scheduleRetry();
    });
  }

  function connect() {
    closeSocket();
    var proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
    var sock;
    try {
      sock = new WebSocket(proto + location.host + '/ws');
    } catch (e) {
      scheduleRetry();
      return;
    }
    ws = sock;
    var gotFirstState = false;
    sock.onopen = function () { retryIndex = 0; };
    sock.onmessage = function (ev) {
      var msg;
      try { msg = JSON.parse(ev.data); } catch (e) { return; }
      if (msg && msg.type === 'state') {
        retryIndex = 0;
        setBanner(false);
        applyState(msg);
        if (!gotFirstState) { gotFirstState = true; reloadImages(); }
      }
    };
    sock.onclose = function () {
      if (ws !== sock) { return; }
      ws = null;
      scheduleRetry();
    };
    sock.onerror = function () { /* onclose sẽ xử lý */ };
  }

  function send(obj) {
    if (ws && ws.readyState === 1) {
      try { ws.send(JSON.stringify(obj)); } catch (e) { /* bỏ qua */ }
    }
  }

  // ---- Đăng nhập ----

  $('pin-form').addEventListener('submit', function (ev) {
    ev.preventDefault();
    var pin = $('pin-input').value.replace(/\s+/g, '');
    var err = $('pin-error');
    if (pin.length !== 6) { err.textContent = 'Nhập đủ 6 chữ số'; err.hidden = false; return; }
    $('pin-go').disabled = true;
    fetch('/api/login', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pin: pin })
    }).then(function (r) {
      $('pin-go').disabled = false;
      if (r.status === 200) { err.hidden = true; retryIndex = 0; connect(); return; }
      return r.json().then(function (j) { return j; }, function () { return {}; }).then(function (j) {
        if (r.status === 401) { err.textContent = 'Sai mã PIN'; }
        else if (r.status === 429) { err.textContent = j.error || 'Nhập sai nhiều lần, thử lại sau'; }
        else { err.textContent = 'Không vào được, thử lại'; }
        err.hidden = false;
        $('pin-input').value = '';
      });
    }, function () {
      $('pin-go').disabled = false;
      err.textContent = 'Không kết nối được, thử lại';
      err.hidden = false;
    });
  });

  // ---- Vẽ màn hình ----

  function imgBase(key, v) {
    return '/img/' + state.sessionId + '/' + encodeURIComponent(key) + '/' + v;
  }

  var IMG_RETRY_MS = [2000, 5000, 10000];

  // Sau khi nối lại: bỏ trạng thái "không còn" và tải lại ảnh của các ô còn hiển thị.
  function reloadImages() {
    for (var k in cells) {
      if (Object.prototype.hasOwnProperty.call(cells, k)) {
        var e = cells[k];
        if (e.timer) { clearTimeout(e.timer); e.timer = null; }
        var failed = e.el.classList.contains('gone') || e.tries > 0;
        e.tries = 0;
        e.el.classList.remove('gone');
        if (failed && e.img.getAttribute('src')) { e.img.src = e.url + '?r=0'; }
      }
    }
  }

  function makeCell(item) {
    var cell = el('div', 'cell');
    var img = el('img');
    img.alt = '';
    img.loading = 'lazy';
    img.decoding = 'async';
    var url = imgBase(item.key, item.v) + '/s.jpg';
    if (observer) {
      img.setAttribute('data-src', url);
      observer.observe(img);
    } else {
      img.src = url;
    }
    var entry = { el: cell, v: item.v, key: item.key, img: img, url: url, tries: 0, timer: null };
    img.onerror = function () {
      if (entry.tries >= IMG_RETRY_MS.length) { cell.classList.add('gone'); return; }
      var wait = IMG_RETRY_MS[entry.tries];
      entry.tries++;
      if (entry.timer) { clearTimeout(entry.timer); }
      entry.timer = setTimeout(function () {
        entry.timer = null;
        img.src = url + '?r=' + entry.tries;
      }, wait);
    };
    var gone = el('div', 'gone-text', 'Ảnh không còn');
    var chk = el('div', 'chk', '✓');
    cell.appendChild(img);
    cell.appendChild(gone);
    cell.appendChild(chk);
    chk.addEventListener('click', function (ev) { ev.stopPropagation(); toggle(entry.key); });
    cell.addEventListener('click', function () { openViewer(entry.key); });
    return entry;
  }

  function isSelected(key) { return state.selected.indexOf(key) >= 0; }

  function locked() {
    return !!(state.share && (state.share.state === 'creating' || state.share.state === 'ready'));
  }

  function renderGrid() {
    var seen = {};
    var i;
    for (i = 0; i < state.items.length; i++) {
      var item = state.items[i];
      seen[item.key] = true;
      var entry = cells[item.key];
      if (entry && entry.v !== item.v) {
        grid.removeChild(entry.el);
        entry = null;
      }
      if (!entry) {
        entry = makeCell(item);
        cells[item.key] = entry;
      }
      var at = grid.children[i] || null;
      if (at !== entry.el) { grid.insertBefore(entry.el, at); }
      if (isSelected(item.key)) { entry.el.classList.add('sel'); } else { entry.el.classList.remove('sel'); }
    }
    for (var k in cells) {
      if (Object.prototype.hasOwnProperty.call(cells, k) && !seen[k]) {
        if (cells[k].el.parentNode) { cells[k].el.parentNode.removeChild(cells[k].el); }
        delete cells[k];
      }
    }
  }

  var lastSessionId;

  function applyState(s) {
    var changedSession = lastSessionId !== s.sessionId;
    lastSessionId = s.sessionId;
    state = {
      sessionId: s.sessionId || null,
      items: s.items || [],
      selected: s.selected || [],
      share: s.share || null
    };
    if (changedSession) {
      for (var k in cells) {
        if (Object.prototype.hasOwnProperty.call(cells, k)) {
          if (cells[k].el.parentNode) { cells[k].el.parentNode.removeChild(cells[k].el); }
          delete cells[k];
        }
      }
      viewer.hidden = true;
    }
    show('gallery');
    renderGrid();
    renderEmpty();
    renderBar();
    renderViewer();
    renderOverlay();
    slideshowCheck();
  }

  function renderEmpty() {
    if (!state.sessionId) {
      emptyEl.textContent = 'Chưa mở buổi chụp nào';
      emptyEl.hidden = false;
    } else if (state.items.length === 0) {
      emptyEl.textContent = 'Chưa có ảnh. Ảnh thợ lưu sẽ hiện ở đây.';
      emptyEl.hidden = false;
    } else {
      emptyEl.hidden = true;
    }
  }

  function allSelected() {
    return state.items.length > 0 && state.selected.length >= state.items.length;
  }

  function renderBar() {
    var n = state.selected.length;
    $('count').textContent = 'Đã chọn ' + n + '/' + state.items.length + ' ảnh';
    var take = $('take');
    take.textContent = n === 0 ? 'Chọn ảnh để lấy' : 'Lấy ' + n + ' ảnh';
    take.disabled = n === 0 || locked();
    var all = $('all');
    all.textContent = allSelected() ? 'Bỏ hết' : 'Chọn hết';
    all.disabled = state.items.length === 0 || locked();
  }

  function setSelection(sel) {
    if (locked() || !state.sessionId) { return; }
    state.selected = sel;
    renderGrid();
    renderBar();
    renderViewer();
    send({ type: 'select', sessionId: state.sessionId, keys: sel });
  }

  $('all').addEventListener('click', function () {
    if (allSelected()) { setSelection([]); return; }
    var keys = [];
    for (var i = 0; i < state.items.length; i++) { keys.push(state.items[i].key); }
    setSelection(keys);
  });

  function toggle(key) {
    if (locked() || !state.sessionId) { return; }
    var sel = state.selected.slice();
    var at = sel.indexOf(key);
    if (at >= 0) { sel.splice(at, 1); } else { sel.push(key); }
    setSelection(sel);
  }

  $('take').addEventListener('click', function () {
    if (state.sessionId && state.selected.length > 0 && !locked()) {
      send({ type: 'take', sessionId: state.sessionId });
    }
  });

  // ---- Xem lớn ----

  function viewerIndex() {
    for (var i = 0; i < state.items.length; i++) {
      if (state.items[i].key === viewerKey) { return i; }
    }
    return -1;
  }

  function openViewer(key) {
    viewerKey = key;
    viewer.hidden = false;
    renderViewer();
  }

  function renderViewer() {
    if (viewer.hidden) { return; }
    var i = viewerIndex();
    if (i < 0) { viewer.hidden = true; return; }
    var item = state.items[i];
    var url = imgBase(item.key, item.v) + '/l.jpg';
    var img = $('v-img');
    if (img.getAttribute('data-url') !== url) {
      img.setAttribute('data-url', url);
      img.src = url;
    }
    var pick = $('v-pick');
    var on = isSelected(item.key);
    pick.textContent = on ? 'Bỏ chọn' : 'Chọn ảnh này';
    if (on) { pick.classList.add('on'); } else { pick.classList.remove('on'); }
    pick.disabled = locked();
    $('v-prev').disabled = i === 0;
    $('v-next').disabled = i === state.items.length - 1;
  }

  function step(d) {
    var i = viewerIndex();
    var j = i + d;
    if (i < 0 || j < 0 || j >= state.items.length) { return; }
    viewerKey = state.items[j].key;
    renderViewer();
  }

  $('v-prev').addEventListener('click', function () { step(-1); });
  $('v-next').addEventListener('click', function () { step(1); });
  $('v-close').addEventListener('click', function () { viewer.hidden = true; });
  $('v-pick').addEventListener('click', function () { if (viewerKey) { toggle(viewerKey); } });

  var touchX = null;
  viewer.addEventListener('touchstart', function (ev) {
    touchX = ev.touches.length === 1 ? ev.touches[0].clientX : null;
  });
  viewer.addEventListener('touchend', function (ev) {
    if (touchX === null || !ev.changedTouches.length) { return; }
    var dx = ev.changedTouches[0].clientX - touchX;
    touchX = null;
    if (dx > 60) { step(-1); } else if (dx < -60) { step(1); }
  });

  // ---- Lớp phủ QR ----

  function renderOverlay() {
    var sh = state.share;
    if (!sh) { overlay.hidden = true; ovBody.textContent = ''; ovBody.removeAttribute('data-kind'); return; }
    var kind = sh.state + ':' + (sh.shareId || '');
    overlay.hidden = false;
    if (sh.state === 'creating') {
      if (ovBody.getAttribute('data-kind') !== kind) {
        ovBody.textContent = '';
        ovBody.appendChild(el('p', 'big', 'Đang tạo mã QR…'));
        ovBody.setAttribute('data-kind', kind);
      }
    } else if (sh.state === 'ready') {
      if (ovBody.getAttribute('data-kind') !== kind) {
        ovBody.textContent = '';
        var qr = el('img');
        qr.alt = 'Mã QR';
        qr.src = '/qr/' + encodeURIComponent(sh.shareId) + '.svg';
        ovBody.appendChild(qr);
        ovBody.appendChild(el('p', 'big', 'Quét bằng camera điện thoại để tải ảnh'));
        ovBody.appendChild(el('p', null, '')).id = 'ov-progress';
        ovBody.appendChild(el('p', 'hint', 'Ảnh sẽ tự xóa sau ' + sh.retentionDays + ' ngày'));
        var done = el('button', 'btn primary', 'Xong');
        done.type = 'button';
        done.addEventListener('click', function () { send({ type: 'done' }); });
        ovBody.appendChild(done);
        ovBody.setAttribute('data-kind', kind);
      }
      var prog = $('ov-progress');
      if (prog) { prog.textContent = 'Đã có ' + sh.copied + '/' + sh.total + ' ảnh'; }
    } else {
      ovBody.textContent = '';
      ovBody.appendChild(el('p', 'big', sh.message || 'Không tạo được mã QR, thử lại'));
      var row = el('div', 'row');
      var retry = el('button', 'btn primary', 'Thử lại');
      retry.type = 'button';
      retry.addEventListener('click', function () {
        if (state.sessionId) { send({ type: 'take', sessionId: state.sessionId }); }
      });
      var back = el('button', 'btn', 'Quay lại');
      back.type = 'button';
      back.addEventListener('click', function () { send({ type: 'dismiss' }); });
      row.appendChild(retry);
      row.appendChild(back);
      ovBody.appendChild(row);
      ovBody.setAttribute('data-kind', kind);
    }
  }

  // ---- Trình chiếu khi rảnh ----
  // Không ai chạm trong IDLE_MS thì chiếu lần lượt ảnh lớn; chạm bất kỳ đâu là thoát về lưới.

  var IDLE_MS = 45000;
  var SLIDE_MS = 5000;
  var slideshow = $('slideshow');
  var ssImgs = [$('ss-a'), $('ss-b')];
  var ssFront = 0;
  var ssIndex = -1;
  var ssTimer = null;
  var idleTimer = null;

  function canSlide() {
    return !screens.gallery.hidden && viewer.hidden && overlay.hidden && state.items.length > 0;
  }

  function slideNext() {
    ssTimer = null;
    if (slideshow.hidden) { return; }
    if (!canSlide()) { stopSlideshow(); return; }
    ssIndex = (ssIndex + 1) % state.items.length;
    var item = state.items[ssIndex];
    var back = ssImgs[1 - ssFront];
    var front = ssImgs[ssFront];
    back.onload = function () {
      back.onload = null;
      back.classList.add('on');
      front.classList.remove('on');
      ssFront = 1 - ssFront;
    };
    back.onerror = function () { back.onerror = null; };
    back.src = imgBase(item.key, item.v) + '/l.jpg';
    ssTimer = setTimeout(slideNext, SLIDE_MS);
  }

  function startSlideshow() {
    if (!canSlide() || !slideshow.hidden) { return; }
    slideshow.hidden = false;
    ssIndex = -1;
    slideNext();
  }

  function stopSlideshow() {
    if (ssTimer) { clearTimeout(ssTimer); ssTimer = null; }
    slideshow.hidden = true;
    ssImgs[0].classList.remove('on');
    ssImgs[1].classList.remove('on');
  }

  function armIdle() {
    if (idleTimer) { clearTimeout(idleTimer); }
    idleTimer = setTimeout(function () { idleTimer = null; startSlideshow(); }, IDLE_MS);
  }

  function onActivity(ev) {
    if (!slideshow.hidden) {
      stopSlideshow();
      if (ev && ev.cancelable) { ev.preventDefault(); }
      if (ev) { ev.stopPropagation(); }
    }
    armIdle();
  }

  function slideshowCheck() {
    if (!slideshow.hidden && !canSlide()) { stopSlideshow(); }
  }

  var ACTIVITY = ['touchstart', 'mousedown', 'keydown', 'wheel'];
  for (var ai = 0; ai < ACTIVITY.length; ai++) {
    document.addEventListener(ACTIVITY[ai], onActivity, { capture: true, passive: false });
  }
  slideshow.addEventListener('click', function (ev) { ev.stopPropagation(); stopSlideshow(); armIdle(); });
  window.addEventListener('scroll', function () { armIdle(); }, { passive: true });
  armIdle();

  boot();
})();
