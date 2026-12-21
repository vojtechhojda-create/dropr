'use strict';

// Skutečná zařízení objevená přes mDNS v místní síti (_dropr._tcp.local.)
(() => {
  const api = window.dropr;
  const PHONE =
    '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/></svg>';

  const list = document.getElementById('nearby');
  const emptyNote = document.getElementById('nearby-empty');
  const title = document.getElementById('nearby-title');
  const phoneName = document.getElementById('nearby-phone-name');
  const subtitle = document.getElementById('nearby-subtitle');
  const endpointHint = document.getElementById('nearby-endpoint-hint');
  const tokenInput = document.getElementById('nearby-token-input');
  const connectBtn = document.getElementById('nearby-connect-btn');

  const pairing = createPairing(document.getElementById('nearby-main'));
  let activeNearbyId = null;
  const seenNearbyIds = new Set();

  function renderNearbyList(nearby) {
    const activeView = Views.current();
    const activeKey = Views.currentKey();
    const newButtons = [];

    list.replaceChildren(
      ...nearby.map((d) => {
        const isNew = !seenNearbyIds.has(d.droprId);
        seenNearbyIds.add(d.droprId);
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'nav-btn';
        if (activeView === 'nearby' && activeKey === d.droprId) btn.classList.add('active');
        btn.dataset.view = 'nearby';
        btn.dataset.key = d.droprId;
        btn.title = `${d.name} · ${d.host}:${d.port}`;

        const wrap = document.createElement('span');
        wrap.className = 'icon-wrap';
        wrap.innerHTML = PHONE;
        const dot = document.createElement('i');
        dot.className = 'status-dot nearby';
        wrap.appendChild(dot);

        const text = document.createElement('span');
        text.className = 'nav-text';
        const b = document.createElement('b');
        b.textContent = d.name;
        const small = document.createElement('small');
        small.textContent = d.roomCode ? `Místnost ${d.roomCode}` : 'Poblíž';
        text.append(b, small);

        btn.append(wrap, text);
        if (isNew) newButtons.push(btn);
        return btn;
      })
    );

    newButtons.forEach((btn) => UI.haptic('tap', btn));
    emptyNote.classList.toggle('hidden', nearby.length > 0);
  }

  function renderNearbyDetail() {
    if (!activeNearbyId) return;
    const peer = DroprApp.getState().nearby.find((x) => x.droprId === activeNearbyId);
    if (!peer) {
      Views.show('home');
      return;
    }
    title.textContent = peer.name;
    phoneName.textContent = peer.name;
    subtitle.textContent = `Poblíž · ${peer.host}:${peer.port} · ID: ${peer.droprId}`;
    endpointHint.textContent = `Pokud ${peer.name} zobrazuje jednorázový token, vlož ho sem pro přímé spárování (${peer.host}:${peer.port}).`;
  }

  connectBtn.addEventListener('click', async () => {
    if (!api || !activeNearbyId) return;
    const peer = DroprApp.getState().nearby.find((x) => x.droprId === activeNearbyId);
    const token = tokenInput.value.trim();
    if (!peer) return;
    if (!token) {
      UI.haptic('error', tokenInput);
      UI.toast('Vlož jednorázový token z telefonu.', 'error');
      return;
    }
    UI.haptic('pair', connectBtn);
    UI.toast(`Připojuji se k ${peer.name}…`, 'info', 2000);
    const res = await api.initiatePairing(peer.host, peer.port, token);
    if (res.ok) {
      UI.haptic('success', 'nearby-main');
      tokenInput.value = '';
      Views.show('device', res.peer ? res.peer.droprId : peer.droprId);
    } else {
      UI.haptic('error', connectBtn);
      UI.toast(res.error || 'Párování se nezdařilo.', 'error');
    }
  });

  document.addEventListener('view:change', (e) => {
    const { name, key } = e.detail;
    if (name !== 'nearby') {
      activeNearbyId = null;
      pairing.stop();
      return;
    }
    activeNearbyId = key;
    tokenInput.value = '';
    renderNearbyDetail();
    pairing.start();
  });

  document.addEventListener('dropr:state', (e) => {
    renderNearbyList(e.detail.nearby || []);
    if (activeNearbyId) renderNearbyDetail();
  });
})();
