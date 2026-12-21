'use strict';

// Pomocné funkce pro UI (formátování, toasty, modál, zvuk, schránka)
const UI = (() => {
  const toastHost = document.getElementById('toast-host');
  const modalBackdrop = document.getElementById('modal-backdrop');
  const modalTitle = document.getElementById('modal-title');
  const modalBody = document.getElementById('modal-body');
  const modalDetail = document.getElementById('modal-detail');
  const modalSas = document.getElementById('modal-sas');
  const modalActions = document.getElementById('modal-actions');

  function formatBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n < 1024) return `${n} B`;
    const kb = n / 1024;
    if (kb < 1024) return `${kb.toFixed(1)} KB`;
    const mb = kb / 1024;
    if (mb < 1024) return `${mb.toFixed(1)} MB`;
    return `${(mb / 1024).toFixed(2)} GB`;
  }

  function formatSpeed(bps) {
    return `${formatBytes(bps)}/s`;
  }

  function formatTimeAgo(ts) {
    if (!ts) return '–';
    const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
    if (diffSec < 15) return 'právě teď';
    if (diffSec < 60) return `před ${diffSec} s`;
    const diffMin = Math.floor(diffSec / 60);
    if (diffMin < 60) return `před ${diffMin} min`;
    const diffH = Math.floor(diffMin / 60);
    if (diffH < 24) return `před ${diffH} h`;
    return new Date(ts).toLocaleDateString('cs-CZ');
  }

  function formatCountdown(seconds) {
    const s = Math.max(0, Math.floor(seconds));
    const m = Math.floor(s / 60);
    return `${m}:${String(s % 60).padStart(2, '0')}`;
  }

  function shortFp(fp) {
    if (!fp || fp.length < 16) return fp || '–';
    const upper = fp.toUpperCase();
    return `${upper.slice(0, 8)}…${upper.slice(-8)}`;
  }

  const HAPTIC_PATTERNS = {
    tap:     { cls: 'bump-soft',    vibe: 12,               ms: 280 },
    drop:    { cls: 'bump-drop',    vibe: [18, 36, 22],     ms: 360 },
    pair:    { cls: 'bump-pair',    vibe: [24, 52, 32],     ms: 380 },
    success: { cls: 'bump-success', vibe: [16, 42, 24],     ms: 420 },
    error:   { cls: 'bump-error',   vibe: [30, 44, 30],     ms: 360 },
  };
  const ALL_BUMP_CLASSES = ['bump', 'bump-soft', 'bump-drop', 'bump-pair', 'bump-success', 'bump-error'];

  function isHapticsEnabled() {
    try {
      const s = typeof Store !== 'undefined' ? Store.getObject('dropr.settings') : {};
      if (s && s.haptics === false) return false;
      if (s && s.motion === false) return false;
      if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) return false;
      return true;
    } catch {
      return true;
    }
  }

  function haptic(kind = 'tap', target = null) {
    if (!isHapticsEnabled()) return;
    const spec = HAPTIC_PATTERNS[kind] || HAPTIC_PATTERNS.tap;

    try {
      if (navigator && typeof navigator.vibrate === 'function') {
        navigator.vibrate(spec.vibe);
      }
    } catch {}

    if (!target) return;
    const el = typeof target === 'string' ? document.getElementById(target) : target;
    if (!el || !el.classList) return;
    el.classList.remove(...ALL_BUMP_CLASSES);
    void el.offsetWidth;
    el.classList.add(spec.cls);
    const cleanup = () => el.classList.remove(spec.cls);
    el.addEventListener('animationend', cleanup, { once: true });
    setTimeout(cleanup, spec.ms + 60);
  }

  function tactileBump(target, soft = false) {
    haptic(soft ? 'tap' : 'drop', target);
  }

  function toast(message, kind = 'info', durationMs = 3000, action = null) {
    if (!message || !toastHost) return;
    const el = document.createElement('div');
    el.className = `toast ${kind}${action && action.label ? ' toast-with-action' : ''}`;
    const span = document.createElement('span');
    span.textContent = message;
    el.appendChild(span);
    if (action && action.label && typeof action.onClick === 'function') {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'toast-action';
      btn.textContent = action.label;
      btn.addEventListener('click', () => {
        action.onClick();
        el.classList.add('toast-out');
        setTimeout(() => el.remove(), 220);
      });
      el.appendChild(btn);
    }
    toastHost.appendChild(el);
    setTimeout(() => {
      if (!el.isConnected) return;
      el.classList.add('toast-out');
      setTimeout(() => el.remove(), 220);
    }, Math.max(300, durationMs));
  }

  async function copyText(text, successMsg = 'Zkopírováno do schránky') {
    if (!text) return false;
    try {
      await navigator.clipboard.writeText(text);
      toast(successMsg, 'ok', 1800);
      return true;
    } catch {
      toast('Nepodařilo se zkopírovat', 'error', 2200);
      return false;
    }
  }

  let audioCtx = null;
  function playChime() {
    try {
      const AudioCtor = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtor) return;
      if (!audioCtx) audioCtx = new AudioCtor();
      const now = audioCtx.currentTime;
      const playTone = (freq, start, dur) => {
        const osc = audioCtx.createOscillator();
        const gain = audioCtx.createGain();
        osc.type = 'sine';
        osc.frequency.setValueAtTime(freq, start);
        gain.gain.setValueAtTime(0.0001, start);
        gain.gain.exponentialRampToValueAtTime(0.12, start + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, start + dur);
        osc.connect(gain);
        gain.connect(audioCtx.destination);
        osc.start(start);
        osc.stop(start + dur + 0.02);
      };
      playTone(587.33, now, 0.16);
      playTone(880, now + 0.1, 0.24);
    } catch {}
  }

  function showModal({ title, body, detailTitle, detailSub, sasCode, actions }) {
    modalTitle.textContent = title || 'Potvrzení';
    modalBody.textContent = body || '';

    if (detailTitle || detailSub) {
      modalDetail.replaceChildren();
      if (detailTitle) {
        const b = document.createElement('b');
        b.textContent = detailTitle;
        modalDetail.appendChild(b);
      }
      if (detailSub) {
        const s = document.createElement('span');
        s.textContent = detailSub;
        modalDetail.appendChild(s);
      }
      modalDetail.classList.remove('hidden');
    } else {
      modalDetail.classList.add('hidden');
    }

    if (sasCode) {
      modalSas.textContent = sasCode.length === 6 ? `${sasCode.slice(0, 3)} ${sasCode.slice(3, 6)}` : sasCode;
      modalSas.classList.remove('hidden');
    } else {
      modalSas.classList.add('hidden');
    }

    modalActions.replaceChildren(
      ...(actions || []).map((a) => {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = `pill-btn ${a.variant || ''}`.trim();
        btn.textContent = a.label;
        btn.addEventListener('click', () => {
          closeModal();
          if (typeof a.onClick === 'function') a.onClick();
        });
        return btn;
      })
    );
    modalBackdrop.classList.remove('hidden');
  }

  function closeModal() {
    modalBackdrop.classList.add('hidden');
  }

  function isModalOpen() {
    return !modalBackdrop.classList.contains('hidden');
  }

  return {
    formatBytes,
    formatSpeed,
    formatTimeAgo,
    formatCountdown,
    shortFp,
    haptic,
    tactileBump,
    toast,
    copyText,
    playChime,
    showModal,
    closeModal,
    isModalOpen,
  };
})();
