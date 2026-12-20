// Zařízení poblíž (ukázková data) – po kliknutí se vpravo ukáže QR kód a kód
(() => {
  const PHONE = '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/></svg>';
  const NEARBY = [
    { id: 'galaxy-s24', name: 'Galaxy S24' },
    { id: 'xiaomi-13t', name: 'Xiaomi 13T' },
    { id: 'redmi-note-12', name: 'Redmi Note 12' },
  ];

  const list = document.getElementById('nearby');
  const emptyNote = document.getElementById('nearby-empty');
  const title = document.getElementById('nearby-title');
  const pairing = createPairing(document.getElementById('nearby-main'));

  list.replaceChildren(...NEARBY.map((d) => {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'nav-btn';
    btn.dataset.view = 'nearby';
    btn.dataset.key = d.id;
    btn.title = `${d.name} · Poblíž`;
    btn.innerHTML = `<span class="icon-wrap">${PHONE}<i class="status-dot nearby"></i></span><span class="nav-text"><b></b><small>Poblíž</small></span>`;
    btn.querySelector('b').textContent = d.name;
    return btn;
  }));
  emptyNote.classList.toggle('hidden', NEARBY.length > 0);

  // Kód se generuje, jen když je stránka otevřená; při přepnutí na jiné zařízení dostane nový
  document.addEventListener('view:change', (e) => {
    const { name, key } = e.detail;
    if (name !== 'nearby') { pairing.stop(); return; }
    const d = NEARBY.find((x) => x.id === key);
    if (d) title.textContent = d.name;
    pairing.start();
  });
})();
