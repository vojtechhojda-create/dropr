// Párování: QR kód, kód ve tvaru 123-456, odpočet (zatím jen vzhled, kód je náhodný)
const PAIR_SECONDS = 120;

// Zástupný QR kód – skutečný přijde s funkcí párování
function placeholderQr(seedStart) {
  const N = 25, S = 10, INK = '#060a08';
  let seed = seedStart;
  const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  const inFinder = (x, y) => (x < 8 && y < 8) || (x >= N - 8 && y < 8) || (x < 8 && y >= N - 8);
  let cells = '';
  for (let y = 0; y < N; y++)
    for (let x = 0; x < N; x++)
      if (!inFinder(x, y) && rnd() > 0.5)
        cells += `<rect x="${x * S}" y="${y * S}" width="${S}" height="${S}" rx="2"/>`;
  const finder = (fx, fy) =>
    `<rect x="${fx * S}" y="${fy * S}" width="${7 * S}" height="${7 * S}" rx="14" fill="${INK}"/>` +
    `<rect x="${(fx + 1) * S}" y="${(fy + 1) * S}" width="${5 * S}" height="${5 * S}" rx="9" fill="#fff"/>` +
    `<rect x="${(fx + 2) * S}" y="${(fy + 2) * S}" width="${3 * S}" height="${3 * S}" rx="6" fill="${INK}"/>`;
  return `<svg viewBox="0 0 ${N * S} ${N * S}"><g fill="${INK}">${cells}</g>${finder(0, 0)}${finder(N - 7, 0)}${finder(0, N - 7)}</svg>`;
}

// Ovládá prvky s atributy data-qr, data-code, data-timer, data-progress, data-copy, data-new uvnitř root
function createPairing(root) {
  const $ = (name) => root.querySelector(`[data-${name}]`);
  const qr = $('qr'), code = $('code'), timer = $('timer'), progress = $('progress'), copy = $('copy');
  let left = PAIR_SECONDS;
  let interval = null;

  function renderTimer() {
    const m = Math.floor(left / 60);
    timer.textContent = `Kód vyprší za ${m}:${String(left % 60).padStart(2, '0')}`;
    progress.style.transform = `scaleX(${left / PAIR_SECONDS})`;
  }
  function newCode() {
    const digits = () => String(Math.floor(Math.random() * 1000)).padStart(3, '0');
    code.textContent = `${digits()}-${digits()}`;
    qr.innerHTML = placeholderQr(1 + Math.floor(Math.random() * 2147483000));
    left = PAIR_SECONDS;
    renderTimer();
  }
  function stop() { clearInterval(interval); interval = null; }
  function start() {
    stop();
    newCode();
    interval = setInterval(() => { left -= 1; if (left <= 0) newCode(); else renderTimer(); }, 1000);
  }

  $('new').addEventListener('click', newCode);
  copy.addEventListener('click', async () => {
    const label = copy.textContent;
    try {
      await navigator.clipboard.writeText(code.textContent);
      copy.textContent = 'Zkopírováno';
      setTimeout(() => { copy.textContent = label; }, 1500);
    } catch {
      /* schránka nemusí být dostupná – nic se neděje */
    }
  });

  return { start, stop };
}
