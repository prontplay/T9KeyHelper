/* T9 KeyHelper GitHub Pages — Interactive Simulator & Release Loader */
(() => {
  'use strict';

  const DEFAULT_RELEASE_URL = 'https://github.com/prontplay/T9KeyHelper/releases/tag/v1.0.0-beta.1';
  const DEFAULT_TAG = 'v1.0.0-beta.1';
  const LONG_PRESS_MS = 500;
  const SEEK_REPEAT_MS = 1000;

  const TRACKS = [
    {
      title: 'Midnight Commute',
      artist: 'Physical Keys Collective',
      duration: 200,
      gradient: 'linear-gradient(135deg, #2563eb 0%, #0ea5e9 55%, #14b8a6 100%)'
    },
    {
      title: 'Pocket Keypad',
      artist: 'T9 Echo',
      duration: 185,
      gradient: 'linear-gradient(135deg, #0f766e 0%, #0d9488 55%, #38bdf8 100%)'
    },
    {
      title: 'Subway Pulse',
      artist: 'Compact Android Unit',
      duration: 234,
      gradient: 'linear-gradient(135deg, #334155 0%, #475569 55%, #1d4ed8 100%)'
    },
    {
      title: 'City Lights Lo-Fi',
      artist: 'Dialtone Radio',
      duration: 162,
      gradient: 'linear-gradient(135deg, #be123c 0%, #e11d48 55%, #fb7185 100%)'
    }
  ];

  // State
  const state = {
    screen: 'am-full',
    lcdTheme: 'light',
    mannerVibrate: false,
    imeVisible: false,
    imeAutoPause: true,
    showMannerToast: true,
    seekSeconds: 5,
    scrollPercent: 45,
    trackIndex: 0,
    miniFocusIndex: 0,
    isPlaying: true,
    positionSec: 42
  };

  // Elements
  const rootEl = document.documentElement;
  const siteThemeBtn = document.getElementById('site-theme-toggle');
  const siteThemeLabel = document.getElementById('site-theme-label');
  const lcdThemeBtn = document.getElementById('lcd-theme-toggle');
  const deviceShell = document.getElementById('device-shell');
  const deviceLcd = document.getElementById('device-lcd');
  const simLiveDesc = document.getElementById('sim-live-desc');
  const simLiveKey = document.getElementById('sim-live-key');

  const lcdRingerBadge = document.getElementById('lcd-ringer-badge');
  const lcdImeBadge = document.getElementById('lcd-ime-badge');
  const lcdHomeManner = document.getElementById('lcd-home-manner');
  const lcdImeOverlay = document.getElementById('lcd-ime-overlay');
  const lcdToast = document.getElementById('lcd-toast');

  const lcdAmArt = document.getElementById('lcd-am-art');
  const lcdAmTitle = document.getElementById('lcd-am-title');
  const lcdAmArtist = document.getElementById('lcd-am-artist');
  const lcdSeekFill = document.getElementById('lcd-seek-fill');
  const lcdDragGhost = document.getElementById('lcd-drag-ghost');
  const lcdTimeCur = document.getElementById('lcd-time-cur');
  const lcdTimeRem = document.getElementById('lcd-time-rem');
  const ctlPrev = document.getElementById('ctl-prev');
  const ctlPlay = document.getElementById('ctl-play');
  const ctlNext = document.getElementById('ctl-next');

  const lcdMiniList = document.getElementById('lcd-mini-list');
  const lcdMiniTitle = document.getElementById('lcd-mini-title');
  const lcdMiniState = document.getElementById('lcd-mini-state');
  const lcdMiniBar = document.getElementById('lcd-mini-bar');

  const lcdScrollBody = document.getElementById('lcd-scroll-body');
  const lcdSwipeTrail = document.getElementById('lcd-swipe-trail');

  const lcdSetHomeSub = document.getElementById('lcd-set-home-sub');
  const lcdSetMediaSub = document.getElementById('lcd-set-media-sub');
  const lcdSetScrollSub = document.getElementById('lcd-set-scroll-sub');
  const lcdSetAdvSub = document.getElementById('lcd-set-adv-sub');

  const simSeekInput = document.getElementById('sim-seek-sec');
  const simSeekVal = document.getElementById('sim-seek-val');
  const simScrollInput = document.getElementById('sim-scroll-pct');
  const simScrollVal = document.getElementById('sim-scroll-val');
  const simToggleToast = document.getElementById('sim-toggle-toast');
  const simToggleImePause = document.getElementById('sim-toggle-ime-pause');
  const btnDemoIme = document.getElementById('btn-demo-ime');

  let toastTimer = null;
  let dragGhostTimer = null;

  // Theme
  function getEffectiveSiteTheme() {
    const saved = rootEl.getAttribute('data-theme');
    if (saved) return saved;
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }

  function applySiteTheme(theme) {
    rootEl.setAttribute('data-theme', theme);
    localStorage.setItem('t9-site-theme', theme);
    const isDark = theme === 'dark';
    siteThemeBtn.setAttribute('aria-pressed', String(isDark));
    siteThemeLabel.textContent = isDark ? 'ライト' : 'ダーク';
  }

  const savedTheme = localStorage.getItem('t9-site-theme');
  if (savedTheme === 'light' || savedTheme === 'dark') {
    applySiteTheme(savedTheme);
  } else {
    siteThemeLabel.textContent = getEffectiveSiteTheme() === 'dark' ? 'ライト' : 'ダーク';
  }

  siteThemeBtn.addEventListener('click', () => {
    const next = getEffectiveSiteTheme() === 'dark' ? 'light' : 'dark';
    applySiteTheme(next);
  });

  lcdThemeBtn.addEventListener('click', () => {
    state.lcdTheme = state.lcdTheme === 'light' ? 'dark' : 'light';
    deviceLcd.setAttribute('data-lcd-theme', state.lcdTheme);
    lcdThemeBtn.textContent = `液晶: ${state.lcdTheme === 'dark' ? 'ダーク' : 'ライト'}`;
  });

  // Formatting helpers
  function fmtTime(sec) {
    const s = Math.max(0, Math.floor(sec));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return `${m}:${String(r).padStart(2, '0')}`;
  }

  function setLiveLog(keyLabel, message) {
    simLiveKey.textContent = keyLabel;
    simLiveDesc.textContent = message;
  }

  function showToast(message) {
    clearTimeout(toastTimer);
    lcdToast.textContent = message;
    lcdToast.classList.add('is-visible');
    toastTimer = setTimeout(() => {
      lcdToast.classList.remove('is-visible');
    }, 1600);
  }

  function flashElement(el, className = 'is-flash', ms = 220) {
    el.classList.remove(className);
    void el.offsetWidth;
    el.classList.add(className);
    setTimeout(() => el.classList.remove(className), ms);
  }

  function triggerVibrationAnim() {
    deviceShell.classList.remove('is-vibrating');
    void deviceShell.offsetWidth;
    deviceShell.classList.add('is-vibrating');
  }

  // Rendering
  function renderScreen() {
    deviceLcd.setAttribute('data-screen', state.screen);
    document.querySelectorAll('.lcd-view').forEach((v) => v.classList.remove('is-active'));
    const activeView = document.getElementById(`lcd-view-${state.screen}`);
    if (activeView) activeView.classList.add('is-active');

    document.querySelectorAll('[data-screen-btn]').forEach((btn) => {
      btn.classList.toggle('is-active', btn.dataset.screenBtn === state.screen);
    });
  }

  function renderRinger() {
    if (state.mannerVibrate) {
      lcdRingerBadge.textContent = 'バイブ';
      lcdRingerBadge.classList.add('is-vibe');
      lcdHomeManner.textContent = 'マナーモード: バイブ';
    } else {
      lcdRingerBadge.textContent = '通常';
      lcdRingerBadge.classList.remove('is-vibe');
      lcdHomeManner.textContent = '着信音: 通常';
    }
  }

  function renderIme() {
    lcdImeOverlay.classList.toggle('is-visible', state.imeVisible);
    lcdImeBadge.hidden = !state.imeVisible;
    btnDemoIme.classList.toggle('is-on', state.imeVisible);
    btnDemoIme.setAttribute('aria-pressed', String(state.imeVisible));
  }

  function renderTrack() {
    const track = TRACKS[state.trackIndex];
    const ratio = Math.max(0, Math.min(100, (state.positionSec / track.duration) * 100));
    const rem = Math.max(0, track.duration - state.positionSec);

    lcdAmTitle.textContent = track.title;
    lcdAmArtist.textContent = track.artist;
    lcdAmArt.style.background = track.gradient;
    lcdAmArt.classList.toggle('is-paused', !state.isPlaying);
    lcdSeekFill.style.width = `${ratio}%`;
    lcdTimeCur.textContent = fmtTime(state.positionSec);
    lcdTimeRem.textContent = `-${fmtTime(rem)}`;
    ctlPlay.textContent = state.isPlaying ? '⏸' : '▶';

    lcdMiniTitle.textContent = track.title;
    lcdMiniState.textContent = state.isPlaying ? '⏸' : '▶';

    renderMiniList();
  }

  function renderMiniList() {
    lcdMiniList.innerHTML = '';
    TRACKS.forEach((t, idx) => {
      const row = document.createElement('div');
      row.className = `lcd-mini-row${idx === state.miniFocusIndex ? ' is-focused' : ''}`;
      const thumb = document.createElement('span');
      thumb.className = 'lcd-mini-thumb';
      thumb.style.background = t.gradient;
      thumb.textContent = idx === state.trackIndex && state.isPlaying ? '▶' : '♪';

      const info = document.createElement('div');
      info.style.minWidth = '0';
      info.innerHTML = `<div style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${t.title}</div><div style="font-size:7.2px;opacity:0.7;">${t.artist}</div>`;

      row.appendChild(thumb);
      row.appendChild(info);
      lcdMiniList.appendChild(row);
    });
  }

  function renderSettingsSummary() {
    lcdSetHomeSub.textContent = `* 起動: ON（Apple Music）/ # マナー: ON`;
    lcdSetMediaSub.textContent = `ON / シーク: ${state.seekSeconds}秒`;
    lcdSetScrollSub.textContent = `ON / 移動量: ${state.scrollPercent}%`;
    lcdSetAdvSub.textContent = `IME一時停止: ${state.imeAutoPause ? 'ON' : 'OFF'} / 長押し: ${LONG_PRESS_MS}ms`;
  }

  function setScreen(next) {
    state.screen = next;
    renderScreen();
  }

  // Actions mirroring AppleMusicAccessibilityService
  function shouldPassthroughForIme(keyLabel) {
    if (state.imeVisible && state.imeAutoPause) {
      setLiveLog(keyLabel, 'IME表示中のため自動パススルー（通常入力へ）');
      showToast('パススルー: 文字入力優先');
      return true;
    }
    return false;
  }

  function doStarLongPress() {
    if (shouldPassthroughForIme('* 長押し')) return;
    if (state.screen !== 'home') {
      setScreen('home');
    }
    setScreen('am-full');
    setLiveLog('* 長押し', 'ホームショートカット → Apple Music を単独起動（標準 Music 抑止）');
    showToast('Apple Music を起動');
  }

  function doPoundLongPress() {
    if (shouldPassthroughForIme('# 長押し')) return;
    if (state.screen !== 'home') {
      setScreen('home');
    }
    state.mannerVibrate = !state.mannerVibrate;
    renderRinger();
    if (state.mannerVibrate) {
      triggerVibrationAnim();
      setLiveLog('# 長押し', 'マナーモード切替 → バイブレーション');
      if (state.showMannerToast) showToast('マナーモード: バイブ');
    } else {
      setLiveLog('# 長押し', 'マナーモード切替 → 通常（着信音）');
      if (state.showMannerToast) showToast('着信音: 通常');
    }
  }

  function doPlayPause() {
    state.isPlaying = !state.isPlaying;
    renderTrack();
    flashElement(ctlPlay);
    const keyName = state.isPlaying ? 'KEYCODE_MEDIA_PLAY' : 'KEYCODE_MEDIA_PAUSE';
    setLiveLog('決定 短押し', `${keyName} を送信 → ${state.isPlaying ? '再生' : '一時停止'}`);
  }

  function doSkip(delta) {
    state.trackIndex = (state.trackIndex + delta + TRACKS.length) % TRACKS.length;
    state.positionSec = 0;
    renderTrack();
    flashElement(delta > 0 ? ctlNext : ctlPrev);
    const label = delta > 0 ? '→ 短押し' : '← 短押し';
    const keyName = delta > 0 ? 'KEYCODE_MEDIA_NEXT' : 'KEYCODE_MEDIA_PREVIOUS';
    setLiveLog(label, `${keyName} → 「${TRACKS[state.trackIndex].title}」`);
  }

  function doSeek(isForward) {
    const track = TRACKS[state.trackIndex];
    const delta = isForward ? state.seekSeconds : -state.seekSeconds;
    state.positionSec = Math.max(0, Math.min(track.duration, state.positionSec + delta));
    renderTrack();

    const pct = Math.max(6, Math.min(94, (state.positionSec / track.duration) * 100));
    lcdDragGhost.textContent = `ドラッグ ${isForward ? '+' : '-'}${state.seekSeconds}s`;
    lcdDragGhost.style.left = `${pct}%`;
    lcdDragGhost.classList.add('is-visible');
    clearTimeout(dragGhostTimer);
    dragGhostTimer = setTimeout(() => {
      lcdDragGhost.classList.remove('is-visible');
    }, 650);

    setLiveLog(
      isForward ? '→ 長押し' : '← 長押し',
      `相対比率ドラッグ（200ms）で ${isForward ? '+' : '-'}${state.seekSeconds}秒シーク → ${fmtTime(state.positionSec)}`
    );
  }

  function doExpandMiniPlayer() {
    flashElement(lcdMiniBar);
    setTimeout(() => {
      setScreen('am-full');
      setLiveLog('決定 短押し', 'ミニプレイヤーバーをタップ → フルプレイヤーを展開');
    }, 120);
  }

  function doPageScroll(scrollUp) {
    const amountPx = Math.max(40, Math.round(lcdScrollBody.clientHeight * (state.scrollPercent / 100)));
    lcdScrollBody.scrollBy({
      top: scrollUp ? -amountPx : amountPx,
      behavior: 'smooth'
    });
    lcdSwipeTrail.classList.remove('is-up', 'is-down');
    void lcdSwipeTrail.offsetWidth;
    lcdSwipeTrail.classList.add(scrollUp ? 'is-down' : 'is-up');

    setLiveLog(
      scrollUp ? '1 キー' : '3 キー',
      `${scrollUp ? '上' : '下'}スクロール（スワイプ量 ${state.scrollPercent}%）`
    );
  }

  function handleShortPress(hwKey) {
    if (shouldPassthroughForIme(hwKey)) return;

    if (state.screen === 'am-full') {
      if (hwKey === 'DPAD_CENTER') return doPlayPause();
      if (hwKey === 'DPAD_LEFT') return doSkip(-1);
      if (hwKey === 'DPAD_RIGHT') return doSkip(1);
      if (hwKey === 'BACK') {
        setScreen('am-mini');
        return setLiveLog('戻る キー', 'Apple Music ミニプレイヤー表示へ');
      }
    } else if (state.screen === 'am-mini') {
      if (hwKey === 'DPAD_CENTER') return doExpandMiniPlayer();
      if (hwKey === 'DPAD_LEFT' || hwKey === 'DPAD_RIGHT') {
        const dir = hwKey === 'DPAD_RIGHT' ? 1 : -1;
        state.miniFocusIndex = (state.miniFocusIndex + dir + TRACKS.length) % TRACKS.length;
        renderMiniList();
        return setLiveLog(
          hwKey === 'DPAD_RIGHT' ? '→ キー' : '← キー',
          'ミニプレイヤー表示中のため通常のフォーカス移動へスルー'
        );
      }
      if (hwKey === 'DPAD_UP' || hwKey === 'DPAD_DOWN') {
        const dir = hwKey === 'DPAD_DOWN' ? 1 : -1;
        state.miniFocusIndex = (state.miniFocusIndex + dir + TRACKS.length) % TRACKS.length;
        renderMiniList();
        return setLiveLog(hwKey === 'DPAD_DOWN' ? '↓ キー' : '↑ キー', 'リスト項目を移動');
      }
    } else if (state.screen === 'scroll') {
      if (hwKey === 'KEY_1') return doPageScroll(true);
      if (hwKey === 'KEY_3') return doPageScroll(false);
    } else if (state.screen === 'home') {
      if (hwKey === 'STAR' || hwKey === 'POUND') {
        return setLiveLog(
          hwKey === 'STAR' ? '* 短押し' : '# 短押し',
          '短押しは誤操作防止のため消費のみ（長押しで発動）'
        );
      }
    }

    setLiveLog(hwKey, '現在の画面ではカスタム処理なし（OSへそのまま送信）');
  }

  function handleLongPressStart(hwKey, btnEl) {
    if (shouldPassthroughForIme(`${hwKey} 長押し`)) return null;

    if (hwKey === 'STAR' && state.screen === 'home') {
      btnEl?.classList.add('is-longpress');
      doStarLongPress();
      return null;
    }
    if (hwKey === 'POUND' && state.screen === 'home') {
      btnEl?.classList.add('is-longpress');
      doPoundLongPress();
      return null;
    }
    if ((hwKey === 'DPAD_LEFT' || hwKey === 'DPAD_RIGHT') && state.screen === 'am-full') {
      const isFwd = hwKey === 'DPAD_RIGHT';
      btnEl?.classList.add('is-longpress');
      doSeek(isFwd);
      return setInterval(() => {
        if (state.screen !== 'am-full') return;
        doSeek(isFwd);
      }, SEEK_REPEAT_MS);
    }
    return null;
  }

  // Bind physical keypad buttons with short & long press support
  document.querySelectorAll('.hw-key').forEach((btn) => {
    const hwKey = btn.dataset.hw;
    let longTimer = null;
    let repeatTimer = null;
    let longTriggered = false;

    const cleanup = () => {
      clearTimeout(longTimer);
      clearInterval(repeatTimer);
      longTimer = null;
      repeatTimer = null;
      btn.classList.remove('is-pressed', 'is-longpress');
    };

    btn.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      deviceShell.focus({ preventScroll: true });
      longTriggered = false;
      btn.classList.add('is-pressed');

      longTimer = setTimeout(() => {
        longTriggered = true;
        repeatTimer = handleLongPressStart(hwKey, btn);
      }, LONG_PRESS_MS);
    });

    btn.addEventListener('pointerup', () => {
      const wasLong = longTriggered;
      cleanup();
      if (!wasLong) {
        handleShortPress(hwKey);
      }
    });

    btn.addEventListener('pointerleave', cleanup);
    btn.addEventListener('pointercancel', cleanup);
  });

  // PC Keyboard support while device is focused
  deviceShell.addEventListener('keydown', (e) => {
    if (e.repeat) return;
    const map = {
      '1': 'KEY_1',
      '3': 'KEY_3',
      '*': 'STAR',
      '#': 'POUND',
      ArrowLeft: 'DPAD_LEFT',
      ArrowRight: 'DPAD_RIGHT',
      ArrowUp: 'DPAD_UP',
      ArrowDown: 'DPAD_DOWN',
      Enter: 'DPAD_CENTER',
      ' ': 'DPAD_CENTER',
      Escape: 'BACK'
    };
    const hwKey = map[e.key];
    if (!hwKey) return;
    e.preventDefault();

    if (hwKey === 'STAR') {
      doStarLongPress();
    } else if (hwKey === 'POUND') {
      doPoundLongPress();
    } else {
      handleShortPress(hwKey);
    }
  });

  // Screen switcher buttons & home app tiles
  document.querySelectorAll('[data-screen-btn]').forEach((btn) => {
    btn.addEventListener('click', () => {
      setScreen(btn.dataset.screenBtn);
      setLiveLog('画面切替', `${btn.textContent} を表示中`);
    });
  });

  document.querySelectorAll('[data-open-screen]').forEach((tile) => {
    tile.addEventListener('click', () => {
      setScreen(tile.dataset.openScreen);
    });
  });

  document.getElementById('lcd-go-mini').addEventListener('click', () => {
    setScreen('am-mini');
    setLiveLog('ミニ表示', 'Apple Music ミニプレイヤーを表示');
  });

  // Quick one-click demo buttons
  document.getElementById('btn-demo-star').addEventListener('click', doStarLongPress);
  document.getElementById('btn-demo-pound').addEventListener('click', doPoundLongPress);
  document.getElementById('btn-demo-seek-back').addEventListener('click', () => {
    if (shouldPassthroughForIme('← 長押し')) return;
    if (state.screen !== 'am-full') setScreen('am-full');
    doSeek(false);
  });
  document.getElementById('btn-demo-seek-fwd').addEventListener('click', () => {
    if (shouldPassthroughForIme('→ 長押し')) return;
    if (state.screen !== 'am-full') setScreen('am-full');
    doSeek(true);
  });
  btnDemoIme.addEventListener('click', () => {
    state.imeVisible = !state.imeVisible;
    renderIme();
    setLiveLog('IME', state.imeVisible ? 'キーボードを表示しました' : 'キーボードを閉じました');
  });

  // Live settings sliders & toggles
  simSeekInput.addEventListener('input', () => {
    state.seekSeconds = Number(simSeekInput.value);
    simSeekVal.textContent = `${state.seekSeconds}秒`;
    renderSettingsSummary();
  });

  simScrollInput.addEventListener('input', () => {
    state.scrollPercent = Number(simScrollInput.value);
    simScrollVal.textContent = `${state.scrollPercent}%`;
    renderSettingsSummary();
  });

  simToggleToast.addEventListener('change', () => {
    state.showMannerToast = simToggleToast.checked;
  });

  simToggleImePause.addEventListener('change', () => {
    state.imeAutoPause = simToggleImePause.checked;
    renderSettingsSummary();
  });

  // Filterable key mapping table
  document.querySelectorAll('.key-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      const filter = chip.dataset.filter;
      document.querySelectorAll('.key-chip').forEach((c) => c.classList.remove('is-active'));
      chip.classList.add('is-active');

      document.querySelectorAll('#key-table-body tr').forEach((row) => {
        const match = filter === 'all' || row.dataset.cat === filter;
        row.classList.toggle('is-hidden', !match);
      });
    });
  });

  // Live playback tick
  setInterval(() => {
    if (!state.isPlaying) return;
    const track = TRACKS[state.trackIndex];
    if (state.positionSec < track.duration) {
      state.positionSec += 1;
    } else {
      state.trackIndex = (state.trackIndex + 1) % TRACKS.length;
      state.positionSec = 0;
    }
    renderTrack();
  }, 1000);

  // Dynamic latest GitHub Release loader (including pre-releases)
  async function loadLatestRelease() {
    try {
      const res = await fetch('https://api.github.com/repos/prontplay/T9KeyHelper/releases?per_page=1');
      if (!res.ok) return;
      const list = await res.json();
      const latest = Array.isArray(list) ? list[0] : null;
      if (!latest || !latest.html_url) return;

      const tag = latest.tag_name || DEFAULT_TAG;
      const headerBtn = document.getElementById('header-download-btn');
      const heroBtn = document.getElementById('hero-download-btn');
      const heroLabel = document.getElementById('hero-release-label');
      const sizeEl = document.getElementById('spec-apk-size');

      if (headerBtn) headerBtn.href = latest.html_url;
      if (heroBtn) heroBtn.href = latest.html_url;
      if (heroLabel) heroLabel.textContent = `${tag} APK をダウンロード`;

      const apkAsset = Array.isArray(latest.assets)
        ? latest.assets.find((a) => a.name && a.name.endsWith('.apk'))
        : null;
      if (apkAsset && typeof apkAsset.size === 'number' && sizeEl) {
        const mb = (apkAsset.size / (1024 * 1024)).toFixed(1);
        sizeEl.textContent = `約 ${mb} MB`;
      }
    } catch {
      // Keep default v1.0.0-beta.1 links
      const headerBtn = document.getElementById('header-download-btn');
      const heroBtn = document.getElementById('hero-download-btn');
      if (headerBtn) headerBtn.href = DEFAULT_RELEASE_URL;
      if (heroBtn) heroBtn.href = DEFAULT_RELEASE_URL;
    }
  }

  // Initial render
  renderScreen();
  renderRinger();
  renderIme();
  renderTrack();
  renderSettingsSummary();
  loadLatestRelease();
})();
