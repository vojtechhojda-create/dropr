'use strict';

// Stránka vybraného spárovaného zařízení (odesílání, důvěra, přejmenování, odebrání)
(() => {
  const api = window.dropr;
  const $ = (id) => document.getElementById(id);

  let activePeerId = null;
  let removeTimer = null;

  const title = $('device-title');
  const sendBtn = $('device-send-files');
  const toggleNoteBtn = $('device-toggle-note');
  const noteBox = $('device-note-box');
  const noteInput = $('device-note-input');
  const removeBtn = $('device-remove');
  const dropTarget = $('device-drop-target');

  function getActivePeer() {
    if (!activePeerId) return null;
    return DroprApp.getState().peers.find((p) => p.droprId === activePeerId) || null;
  }

  function renderPeer() {
    const peer = getActivePeer();
    if (!peer) {
      if (Views.current() === 'device') Views.show('home');
      return;
    }
    const online = DroprApp.isPeerOnline(peer);
    if (document.activeElement !== title) title.value = peer.name;
    $('device-phone-name').textContent = peer.name;
    $('device-phone-chip').textContent = peer.trust === 'block' ? 'Blokováno' : online ? 'Dostupné' : 'Offline';
    $('device-phone-dot').className = `dot ${online ? '' : 'offline'}`.trim();

    $('device-status').textContent = online
      ? `Dostupné · ${peer.lastHost || 'místní síť'}${peer.lastPort ? ':' + peer.lastPort : ''}`
      : 'Spárováno · čeká na připojení do stejné Wi-Fi';
    $('device-info-state').textContent = peer.trust === 'block' ? 'Blokováno' : online ? 'Dostupné' : 'Offline';
    $('device-info-endpoint').textContent = peer.lastHost ? `${peer.lastHost}${peer.lastPort ? ':' + peer.lastPort : ''}` : '–';
    $('device-info-id').textContent = peer.droprId;
    $('device-info-fp').textContent = UI.shortFp(peer.fingerprintSha256);
    $('device-info-fp').title = peer.fingerprintSha256;
    $('device-info-seen').textContent = UI.formatTimeAgo(peer.lastSeenMs);

    const canSend = peer.trust !== 'block' && peer.send !== false;
    sendBtn.disabled = !canSend;
    toggleNoteBtn.disabled = !canSend;

    document.querySelectorAll('input[name="trust"]').forEach((r) => {
      r.checked = r.value === peer.trust;
    });
    document.querySelectorAll('input[data-device]').forEach((el) => {
      el.checked = peer[el.dataset.device] !== false;
    });
  }

  // ---------- Přejmenování ----------
  let renameTimer = null;
  title.addEventListener('input', () => {
    const peer = getActivePeer();
    const name = title.value.trim();
    if (!peer || !name || !api) return;
    clearTimeout(renameTimer);
    renameTimer = setTimeout(() => api.updatePeer(peer.droprId, { name }), 250);
  });
  title.addEventListener('blur', () => {
    const peer = getActivePeer();
    if (peer && !title.value.trim()) title.value = peer.name;
  });
  title.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') title.blur();
    if (e.key === 'Escape') {
      const peer = getActivePeer();
      if (peer) title.value = peer.name;
      title.blur();
    }
  });

  // ---------- Akce odesílání ----------
  sendBtn.addEventListener('click', async () => {
    const peer = getActivePeer();
    if (!peer || !api) return;
    const files = await api.pickFiles();
    if (files && files.length > 0) {
      UI.haptic('drop', sendBtn);
      DroprApp.sendFilesToPeer(peer.droprId, files);
    }
  });

  toggleNoteBtn.addEventListener('click', () => {
    noteBox.classList.toggle('hidden');
    if (!noteBox.classList.contains('hidden')) noteInput.focus();
  });
  $('device-note-cancel').addEventListener('click', () => {
    noteBox.classList.add('hidden');
    noteInput.value = '';
  });
  $('device-note-send').addEventListener('click', async () => {
    const peer = getActivePeer();
    const text = noteInput.value.trim();
    if (!peer || !text || !api) return;
    const res = await api.sendText(peer.droprId, text);
    if (res.ok) {
      UI.haptic('success', dropTarget);
      noteBox.classList.add('hidden');
      noteInput.value = '';
    } else if (res.error) {
      UI.haptic('error', noteBox);
      UI.toast(res.error, 'error');
    }
  });

  $('device-copy-id').addEventListener('click', () => {
    const peer = getActivePeer();
    if (peer) {
      UI.haptic('tap', 'device-copy-id');
      UI.copyText(peer.droprId, 'Dropr ID zkopírováno');
    }
  });

  // Drag & drop souborů na detail zařízení
  dropTarget.addEventListener('dragover', (e) => {
    e.preventDefault();
  });
  dropTarget.addEventListener('drop', (e) => {
    e.preventDefault();
    const peer = getActivePeer();
    if (!peer) return;
    const paths = DroprApp.extractDroppedPaths(e);
    if (paths.length > 0) {
      UI.haptic('drop', dropTarget);
      DroprApp.sendFilesToPeer(peer.droprId, paths);
    }
  });

  // ---------- Volby důvěry a nastavení zařízení ----------
  document.querySelectorAll('input[name="trust"]').forEach((r) =>
    r.addEventListener('change', () => {
      const peer = getActivePeer();
      if (peer && api) api.updatePeer(peer.droprId, { trust: r.value });
    })
  );
  document.querySelectorAll('input[data-device]').forEach((el) =>
    el.addEventListener('change', () => {
      const peer = getActivePeer();
      if (peer && api) api.updatePeer(peer.droprId, { [el.dataset.device]: el.checked });
    })
  );

  // ---------- Odebrání (dvoukrokové) ----------
  removeBtn.addEventListener('click', () => {
    const peer = getActivePeer();
    if (!peer || !api) return;
    if (!removeBtn.classList.contains('confirm')) {
      removeBtn.classList.add('confirm');
      removeBtn.textContent = 'Opravdu?';
      removeTimer = setTimeout(() => {
        removeBtn.classList.remove('confirm');
        removeBtn.textContent = 'Odebrat';
      }, 3000);
      return;
    }
    clearTimeout(removeTimer);
    removeBtn.classList.remove('confirm');
    removeBtn.textContent = 'Odebrat';
    api.forgetPeer(peer.droprId);
    UI.toast(`Zařízení ${peer.name} odebráno.`, 'info', 2200);
    Views.show('home');
  });

  document.addEventListener('view:change', (e) => {
    if (e.detail.name === 'device') {
      activePeerId = e.detail.key;
      noteBox.classList.add('hidden');
      renderPeer();
    } else {
      activePeerId = null;
    }
  });

  document.addEventListener('dropr:state', () => {
    if (activePeerId) renderPeer();
  });
})();
