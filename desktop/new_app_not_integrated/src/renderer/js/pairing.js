// Skutečné párování: generuje jednorázový ticket dropr://pair?... a skutečný skenovatelný QR kód
const PAIR_SECONDS = 120;

function createPairing(root) {
  const $ = (name) => root.querySelector(`[data-${name}]`);
  const qr = $('qr');
  const code = $('code');
  const timer = $('timer');
  const progress = $('progress');
  const copyUriBtn = $('copy-uri');
  const newBtn = $('new');

  let expiresAt = 0;
  let currentUri = '';
  let interval = null;

  function renderTimer() {
    const left = Math.max(0, Math.round((expiresAt - Date.now()) / 1000));
    if (timer) timer.textContent = `Kód vyprší za ${UI.formatCountdown(left)}`;
    if (progress) progress.style.transform = `scaleX(${Math.min(1, left / PAIR_SECONDS)})`;
    return left;
  }

  async function newCode() {
    if (!window.dropr) {
      if (code) code.textContent = '–––';
      return;
    }
    try {
      const ticket = await window.dropr.createPairingTicket();
      currentUri = ticket.uri || '';
      if (code) code.textContent = ticket.displayCode || '–';
      if (qr) qr.innerHTML = ticket.qrSvg || '';
      expiresAt = ticket.expiresAt || Date.now() + PAIR_SECONDS * 1000;
      renderTimer();
    } catch {
      if (code) code.textContent = 'Chyba';
    }
  }

  function stop() {
    if (interval) {
      clearInterval(interval);
      interval = null;
    }
  }

  function start() {
    stop();
    newCode();
    interval = setInterval(() => {
      if (renderTimer() <= 0) newCode();
    }, 1000);
  }

  if (newBtn) {
    newBtn.addEventListener('click', () => {
      UI.haptic('pair', qr || newBtn);
      newCode();
    });
  }
  if (copyUriBtn) {
    copyUriBtn.addEventListener('click', () => {
      if (currentUri) {
        UI.haptic('tap', copyUriBtn);
        UI.copyText(currentUri, 'Párovací odkaz zkopírován');
      }
    });
  }

  return { start, stop, refresh: newCode };
}
