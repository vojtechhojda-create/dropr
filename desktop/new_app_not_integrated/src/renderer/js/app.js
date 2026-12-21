'use strict';

// Hlavní stav aplikace a propojení mezi Electron IPC a jednotlivými obrazovkami
const DroprApp = (() => {
  const api = window.dropr;
  const $ = (id) => document.getElementById(id);

  const state = {
    info: { droprId: '–', deviceName: 'PC', fingerprintHex: '', port: -1, localIp: '–', downloadDir: '', roomCode: '' },
    peers: [],
    nearby: [],
    discoveredIds: new Set(),
    history: [],
    browserShare: { active: false, status: 'idle' },
    autoCopyClipboard: false,
  };
  let activePaused = false;
  let peersInitialized = false;
  const knownPeerIds = new Set();

  const PHONE_SVG =
    '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/></svg>';

  const isPeerOnline = (peer) => state.discoveredIds.has(peer.droprId) || Boolean(peer.lastHost && peer.lastPort > 0);
  const getSettings = () => Store.getObject('dropr.settings');

  // --- Home view ---
  function renderHome() {
    $('home-pc-name').textContent = state.info.deviceName || 'Dropr pro Windows';
    $('home-dropr-id').textContent = state.info.droprId || '–';
    $('home-local-ip').textContent = state.info.port > 0 ? `${state.info.localIp}:${state.info.port}` : state.info.localIp || '–';
    const ready = state.info.port > 0;
    $('home-server-state').textContent = ready ? 'Připraveno k přijímání' : 'Spouštím server…';
    $('home-server-dot').className = ready ? 'dot' : 'dot offline';
    $('quick-received-sub').textContent =
      state.history.length > 0 ? `${state.history.length} uložených položek` : 'Otevřít historii a složku';
  }

  // --- Paired devices sidebar ---
  function renderPairedSidebar() {
    const list = $('devices');
    const empty = $('devices-empty');
    empty.classList.toggle('hidden', state.peers.length > 0);

    const activeView = Views.current();
    const activeKey = Views.currentKey();

    list.replaceChildren(
      ...state.peers.map((p) => {
        const online = isPeerOnline(p);
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'nav-btn';
        if (activeView === 'device' && activeKey === p.droprId) btn.classList.add('active');
        btn.dataset.view = 'device';
        btn.dataset.key = p.droprId;
        btn.title = `${p.name} · ${online ? 'Dostupné' : 'Offline'}`;

        const wrap = document.createElement('span');
        wrap.className = 'icon-wrap';
        wrap.innerHTML = PHONE_SVG;
        const dot = document.createElement('i');
        dot.className = `status-dot ${online ? 'online' : ''}`;
        wrap.appendChild(dot);

        const text = document.createElement('span');
        text.className = 'nav-text';
        const b = document.createElement('b');
        b.textContent = p.name;
        const small = document.createElement('small');
        small.textContent = p.trust === 'block' ? 'Blokováno' : online ? 'Dostupné' : 'Spárováno';
        text.append(b, small);

        btn.append(wrap, text);

        // Drag & drop souborů přímo na spárované zařízení v sidebaru
        btn.addEventListener('dragover', (e) => {
          e.preventDefault();
          btn.classList.add('drag-over');
        });
        btn.addEventListener('dragleave', () => btn.classList.remove('drag-over'));
        btn.addEventListener('drop', (e) => {
          e.preventDefault();
          e.stopPropagation();
          btn.classList.remove('drag-over');
          const paths = extractDroppedPaths(e);
          if (paths.length > 0) {
            UI.haptic('drop', btn);
            sendFilesToPeer(p.droprId, paths);
          }
        });

        return btn;
      })
    );
  }

  // --- Received history ---
  function renderHistory() {
    const badge = $('received-badge');
    badge.textContent = String(state.history.length);
    badge.classList.toggle('hidden', state.history.length === 0);

    const list = $('received-list');
    const empty = $('received-empty');
    $('received-count-label').textContent = state.history.length
      ? `Historie (${state.history.length})`
      : 'Historie';

    empty.classList.toggle('hidden', state.history.length > 0);
    list.classList.toggle('hidden', state.history.length === 0);

    list.replaceChildren(
      ...state.history.map((item) => {
        const row = document.createElement('div');
        row.className = 'row';

        const text = document.createElement('span');
        text.className = 'row-text';
        const b = document.createElement('b');
        b.textContent = item.fileName;
        const small = document.createElement('small');
        small.textContent = `${item.senderName} · ${UI.formatBytes(item.sizeBytes)} · ${UI.formatTimeAgo(item.receivedAt)} · ${item.via || 'mTLS'}`;
        text.append(b, small);

        const actions = document.createElement('span');
        actions.className = 'row-actions';

        const openBtn = document.createElement('button');
        openBtn.type = 'button';
        openBtn.className = 'pill-btn sm';
        openBtn.textContent = 'Otevřít';
        openBtn.addEventListener('click', () => api && api.openFile(item.filePath));

        const dirBtn = document.createElement('button');
        dirBtn.type = 'button';
        dirBtn.className = 'pill-btn sm';
        dirBtn.textContent = 'Složka';
        dirBtn.addEventListener('click', () => api && api.showInFolder(item.filePath));

        const rmBtn = document.createElement('button');
        rmBtn.type = 'button';
        rmBtn.className = 'pill-btn sm danger';
        rmBtn.textContent = '×';
        rmBtn.title = 'Odebrat záznam z historie';
        rmBtn.addEventListener('click', () => api && api.removeHistory(item.id));

        actions.append(openBtn, dirBtn, rmBtn);
        row.append(text, actions);
        return row;
      })
    );
    renderHome();
  }

  // --- Browser QR share ---
  let shareTimer = null;
  function renderBrowserShare(shareState) {
    state.browserShare = shareState || { active: false, status: 'idle' };
    const idleCard = $('share-idle-card');
    const activeCard = $('share-active-card');
    const showActive = Boolean(state.browserShare.url && state.browserShare.status !== 'idle');

    idleCard.classList.toggle('hidden', showActive);
    activeCard.classList.toggle('hidden', !showActive);

    if (shareTimer) {
      clearInterval(shareTimer);
      shareTimer = null;
    }

    if (!showActive) return;

    $('share-file-name').textContent = `${state.browserShare.fileName || 'Soubor'} (${UI.formatBytes(state.browserShare.sizeBytes)})`;
    $('share-url').textContent = state.browserShare.url || '–';
    if (state.browserShare.qrSvg) $('share-qr').innerHTML = state.browserShare.qrSvg;

    const statusText = $('share-status-text');
    const progressLabel = $('share-progress-label');
    const progressBar = $('share-progress-bar');

    if (state.browserShare.status === 'ready') {
      statusText.textContent = 'Naskenuj QR kód telefonem. Přenos běží po místní Wi-Fi (nešifrované HTTP).';
      progressLabel.textContent = 'Čekám na stažení';
    } else if (state.browserShare.status === 'downloading') {
      const pct = Math.round((state.browserShare.progress || 0) * 100);
      statusText.textContent = `Stahuje se… ${pct} %`;
      progressLabel.textContent = `Odesílání ${pct} %`;
    } else if (state.browserShare.status === 'completed') {
      statusText.textContent = 'Staženo! Jednorázový odkaz byl automaticky zneplatněn.';
      progressLabel.textContent = 'Dokončeno';
    } else if (state.browserShare.status === 'expired') {
      statusText.textContent = 'Odkaz vypršel a port byl uzavřen.';
      progressLabel.textContent = 'Vypršelo';
    } else if (state.browserShare.status === 'error') {
      statusText.textContent = state.browserShare.error || 'Sdílení skončilo chybou.';
      progressLabel.textContent = 'Chyba';
    }

    const updateTimer = () => {
      if (!state.browserShare.expiresAt) return;
      const left = Math.max(0, Math.round((state.browserShare.expiresAt - Date.now()) / 1000));
      $('share-timer').textContent = left > 0 ? `Vyprší za ${UI.formatCountdown(left)}` : 'Vypršelo';
      progressBar.style.transform = `scaleX(${Math.min(1, left / 600)})`;
    };
    updateTimer();
    if (state.browserShare.status === 'ready' || state.browserShare.status === 'downloading') {
      shareTimer = setInterval(updateTimer, 1000);
    }
  }

  async function startShareWithFile(filePath) {
    if (!api || !filePath) return;
    const res = await api.startBrowserShare(filePath);
    if (res.status === 'error') {
      UI.toast(res.error || 'Nepodařilo se spustit sdílení', 'error');
      return;
    }
    Views.show('share');
    renderBrowserShare(res);
    UI.haptic('drop', 'share-active-card');
  }

  // --- Přenosy & Drag-and-Drop ---
  function extractDroppedPaths(e) {
    if (!e.dataTransfer || !e.dataTransfer.files) return [];
    const out = [];
    for (const file of e.dataTransfer.files) {
      const p = api && api.getPathForFile ? api.getPathForFile(file) : file.path;
      if (p) out.push(p);
    }
    return out;
  }

  async function sendFilesToPeer(peerId, filePaths) {
    if (!api || !peerId || !filePaths.length) return;
    const res = await api.sendFiles(peerId, filePaths);
    if (!res.ok && res.error) UI.toast(res.error, 'error');
  }

  // --- Transfer progress bar ---
  function showProgress(p) {
    const bar = $('transfer-bar');
    bar.classList.remove('hidden');
    activePaused = Boolean(p.paused);
    const dir = activePaused ? 'Pozastaveno' : p.incoming ? 'Přijímám' : 'Odesílám';
    const queue = p.queueTotal > 1 ? ` · ${p.queueIndex}/${p.queueTotal}` : '';
    $('transfer-title').textContent = `${dir}: ${p.fileName} (${p.peerName})${queue}`;
    const pct = p.totalBytes > 0 ? Math.min(100, (p.transferredBytes / p.totalBytes) * 100) : 0;
    $('transfer-progress').style.width = `${pct.toFixed(1)}%`;
    $('transfer-bytes').textContent = `${UI.formatBytes(p.transferredBytes)} / ${UI.formatBytes(p.totalBytes)}`;
    const pauseBtn = $('transfer-pause');
    if (pauseBtn) pauseBtn.textContent = activePaused ? 'Pokračovat' : 'Pozastavit';
    if (activePaused) {
      $('transfer-speed').textContent = 'Pozastaveno';
    } else {
      const eta = typeof Monitor !== 'undefined' ? Monitor.formatEta(p.etaSeconds) : '';
      $('transfer-speed').textContent = eta && eta !== '–' ? `${UI.formatSpeed(p.bytesPerSecond)} · ${eta}` : UI.formatSpeed(p.bytesPerSecond);
      if (typeof Monitor !== 'undefined') Monitor.pushTransferSample(p.bytesPerSecond, p.incoming);
    }
  }

  function hideProgress() {
    activePaused = false;
    $('transfer-bar').classList.add('hidden');
    $('transfer-progress').style.width = '0%';
    const pauseBtn = $('transfer-pause');
    if (pauseBtn) pauseBtn.textContent = 'Pozastavit';
    if (typeof Monitor !== 'undefined') Monitor.clearTransferSparkline();
  }

  // --- Prompts z hlavního procesu ---
  function handlePrompt(prompt) {
    if (!api || !prompt) return;
    if (prompt.kind === 'pairing') {
      UI.showModal({
        title: prompt.incoming ? 'Žádost o spárování' : 'Potvrď párování',
        body: 'Ověř, že obě zařízení zobrazují stejný 6místný bezpečnostní kód.',
        detailTitle: prompt.peerName,
        detailSub: `ID: ${prompt.peerId} · Otisk: ${UI.shortFp(prompt.fingerprintHex)}`,
        sasCode: prompt.sixDigitCode,
        actions: [
          {
            label: 'Odmítnout',
            onClick: () => {
              UI.haptic('tap');
              api.respondPrompt(prompt.id, false);
            },
          },
          {
            label: 'Spárovat',
            variant: 'primary',
            onClick: () => {
              UI.haptic('pair');
              api.respondPrompt(prompt.id, true);
            },
          },
        ],
      });
      UI.haptic('pair', document.querySelector('#modal-backdrop .modal-card'));
    } else if (prompt.kind === 'incoming') {
      const s = getSettings();
      if (s.notify !== false && prompt.notify !== false) {
        api.showNotification({
          title: 'Příchozí soubor – Dropr',
          body: `${prompt.senderName} posílá ${prompt.fileName} (${UI.formatBytes(prompt.sizeBytes)})`,
        });
      }
      UI.showModal({
        title: 'Přijmout soubor?',
        body: `Zařízení ${prompt.senderName} ti chce poslat soubor přes šifrované spojení mTLS.`,
        detailTitle: prompt.fileName,
        detailSub: `Velikost: ${UI.formatBytes(prompt.sizeBytes)}`,
        actions: [
          { label: 'Odmítnout', onClick: () => api.respondPrompt(prompt.id, false) },
          { label: 'Přijmout', variant: 'primary', onClick: () => api.respondPrompt(prompt.id, true) },
        ],
      });
    } else if (prompt.kind === 'overwrite') {
      UI.showModal({
        title: 'Soubor už existuje',
        body: `Ve složce pro přijaté soubory už existuje položka od ${prompt.senderName}. Co chceš udělat?`,
        detailTitle: prompt.fileName,
        actions: [
          { label: 'Přeskočit', onClick: () => api.respondPrompt(prompt.id, 'cancel') },
          { label: 'Přejmenovat', onClick: () => api.respondPrompt(prompt.id, 'rename') },
          { label: 'Přepsat', variant: 'primary', onClick: () => api.respondPrompt(prompt.id, 'overwrite') },
        ],
      });
    }
  }

  // --- Bind UI actions ---
  const addPairing = createPairing($('add-pair-card'));
  document.addEventListener('view:change', (e) => {
    if (e.detail.name === 'add') addPairing.start();
    else addPairing.stop();
  });

  $('home-add-device').addEventListener('click', () => {
    UI.haptic('pair', 'home-add-device');
    Views.show('add');
  });
  $('quick-pair').addEventListener('click', () => {
    UI.haptic('pair', 'quick-pair');
    Views.show('add');
  });
  $('quick-share').addEventListener('click', () => Views.show('share'));
  $('quick-received').addEventListener('click', () => Views.show('received'));
  const quickMonitor = $('quick-monitor');
  if (quickMonitor) quickMonitor.addEventListener('click', () => Views.show('monitor'));
  $('home-rescan').addEventListener('click', async () => {
    if (!api) return;
    const res = await api.rescanNetwork();
    if (res.info) state.info = res.info;
    state.nearby = res.nearby || [];
    state.discoveredIds = new Set(res.discoveredIds || []);
    emitStateUpdate();
    UI.toast('Síť obnovena', 'info', 1600);
  });

  const pickAndShare = async () => {
    if (!api) return;
    const files = await api.pickFiles();
    if (files && files[0]) startShareWithFile(files[0]);
  };
  $('home-share-pick').addEventListener('click', pickAndShare);
  $('share-pick-file').addEventListener('click', pickAndShare);
  $('share-pick-another').addEventListener('click', pickAndShare);
  $('share-stop').addEventListener('click', () => api && api.stopBrowserShare());
  $('share-copy-url').addEventListener('click', () => {
    if (state.browserShare.url) {
      UI.copyText(state.browserShare.url, 'Odkaz zkopírován');
      UI.tactileBump('share-copy-url', true);
    }
  });

  const homeSendAll = $('home-send-all');
  if (homeSendAll) {
    homeSendAll.addEventListener('click', async () => {
      if (!api) return;
      const files = await api.pickFiles();
      if (!files || !files.length) return;
      UI.tactileBump(homeSendAll);
      const res = await api.sendToAll(files);
      if (res && res.ok) {
        UI.toast(`Odesláno do ${res.sentCount} zařízení`, 'ok', 2800);
        UI.tactileBump('home-dropzone', true);
      } else {
        UI.toast((res && res.error) || `Odesláno ${res ? res.sentCount || 0 : 0}/${res ? res.totalCount || 0 : 0} zařízení`, 'error', 3200);
      }
    });
  }

  const homeSendClip = $('home-send-clipboard');
  if (homeSendClip) {
    homeSendClip.addEventListener('click', async () => {
      if (!api) return;
      UI.tactileBump(homeSendClip);
      const res = await api.sendClipboard();
      if (res && res.ok) {
        UI.toast(`Schránka odeslána (${res.sentCount} zařízení)`, 'ok', 2400);
      } else {
        UI.toast((res && res.error) || 'Nepodařilo se odeslat schránku.', 'error', 2800);
      }
    });
  }

  const transferPauseBtn = $('transfer-pause');
  if (transferPauseBtn) {
    transferPauseBtn.addEventListener('click', async () => {
      if (!api) return;
      UI.tactileBump(transferPauseBtn, true);
      if (activePaused) await api.resumeTransfer();
      else await api.pauseTransfer();
    });
  }

  $('transfer-cancel').addEventListener('click', () => api && api.cancelTransfer());

  // Home dropzone
  const homeDrop = $('home-dropzone');
  homeDrop.addEventListener('dragover', (e) => {
    e.preventDefault();
    homeDrop.classList.add('drag-over');
  });
  homeDrop.addEventListener('dragleave', () => homeDrop.classList.remove('drag-over'));
  homeDrop.addEventListener('drop', (e) => {
    e.preventDefault();
    homeDrop.classList.remove('drag-over');
    const paths = extractDroppedPaths(e);
    if (paths.length > 0) {
      UI.haptic('drop', homeDrop);
      startShareWithFile(paths[0]);
    }
  });

  // Add device: paste link
  $('add-link-submit').addEventListener('click', async () => {
    if (!api) return;
    const raw = $('add-link-input').value.trim();
    if (!raw) return;
    const parsed = await api.parseLink(raw);
    if (!parsed) {
      UI.haptic('error', 'add-link-input');
      UI.toast('Neplatný Dropr odkaz.', 'error');
      return;
    }
    if (parsed.type === 'pair') {
      if (!parsed.host || !parsed.port) {
        $('manual-token').value = parsed.token;
        UI.toast('Odkaz neobsahuje IP adresu a port – doplň je níže.', 'info');
        return;
      }
      UI.haptic('pair', 'add-link-submit');
      UI.toast(`Připojuji se k ${parsed.name}…`, 'info', 2000);
      const res = await api.initiatePairing(parsed.host, parsed.port, parsed.token);
      if (!res.ok) {
        UI.haptic('error', 'add-link-submit');
        UI.toast(res.error || 'Párování se nezdařilo.', 'error');
      } else {
        UI.haptic('success', 'add-pair-card');
        $('add-link-input').value = '';
      }
    } else if (parsed.type === 'hotspot') {
      UI.haptic('pair');
      UI.showModal({
        title: 'Offline hotspot',
        body: 'Připoj tento počítač k Wi-Fi síti telefonu a poté spusť párování:',
        detailTitle: `SSID: ${parsed.ssid}`,
        detailSub: `Heslo: ${parsed.password} · Port: ${parsed.port} · Token: ${parsed.token}`,
        actions: [
          { label: 'Zkopírovat heslo', onClick: () => UI.copyText(parsed.password, 'Heslo zkopírováno') },
          {
            label: 'Připojit (192.168.49.1)',
            variant: 'primary',
            onClick: () => {
              UI.haptic('pair');
              api.initiatePairing('192.168.49.1', parsed.port, parsed.token);
            },
          },
        ],
      });
    } else if (parsed.type === 'http') {
      UI.haptic('drop', 'add-link-submit');
      UI.toast('Stahuji soubor z Browser QR odkazu…', 'info', 2000);
      const res = await api.downloadBrowserLink(parsed.url);
      if (!res.ok) {
        UI.haptic('error', 'add-link-submit');
        UI.toast(res.message || res.error || 'Stahování selhalo.', 'error');
      } else {
        UI.haptic('success', 'add-link-submit');
        $('add-link-input').value = '';
      }
    }
  });

  // Manual connect
  $('manual-connect').addEventListener('click', async () => {
    if (!api) return;
    const host = $('manual-host').value.trim();
    const port = Number($('manual-port').value);
    const token = $('manual-token').value.trim();
    if (!host || !port || !token) {
      UI.haptic('error', 'manual-connect');
      UI.toast('Vyplň IP adresu, port i token.', 'error');
      return;
    }
    UI.haptic('pair', 'manual-connect');
    UI.toast('Připojuji se…', 'info', 1800);
    const res = await api.initiatePairing(host, port, token);
    if (!res.ok) {
      UI.haptic('error', 'manual-connect');
      UI.toast(res.error || 'Párování se nezdařilo.', 'error');
    } else {
      UI.haptic('success', 'add-pair-card');
      $('manual-token').value = '';
    }
  });

  // Received history actions
  $('received-open-folder').addEventListener('click', () => {
    if (api && state.info.downloadDir) api.openFolder(state.info.downloadDir);
  });
  let clearTimer = null;
  $('received-clear').addEventListener('click', (e) => {
    const btn = e.currentTarget;
    if (!btn.classList.contains('confirm')) {
      btn.classList.add('confirm');
      btn.textContent = 'Opravdu?';
      clearTimer = setTimeout(() => {
        btn.classList.remove('confirm');
        btn.textContent = 'Vyčistit';
      }, 3000);
      return;
    }
    clearTimeout(clearTimer);
    btn.classList.remove('confirm');
    btn.textContent = 'Vyčistit';
    if (api) api.clearHistory();
  });

  function emitStateUpdate() {
    renderHome();
    renderPairedSidebar();
    renderHistory();
    document.dispatchEvent(new CustomEvent('dropr:state', { detail: state }));
  }

  // --- Initial load & IPC subscriptions ---
  if (api) {
    api.onInfo((info) => {
      state.info = { ...state.info, ...info };
      emitStateUpdate();
    });
    api.onPeers((peers) => {
      const next = Array.isArray(peers) ? peers : [];
      const newIds = peersInitialized
        ? next.filter((p) => !knownPeerIds.has(p.droprId)).map((p) => p.droprId)
        : [];
      state.peers = next;
      knownPeerIds.clear();
      next.forEach((p) => knownPeerIds.add(p.droprId));
      peersInitialized = true;
      emitStateUpdate();
      if (newIds.length > 0) {
        const el = document.querySelector(`#devices .nav-btn[data-key="${CSS.escape(newIds[0])}"]`);
        UI.haptic('success', el || 'devices');
      }
    });
    api.onNearby(({ nearby, discoveredIds }) => {
      state.nearby = Array.isArray(nearby) ? nearby : [];
      state.discoveredIds = new Set(discoveredIds || []);
      emitStateUpdate();
    });
    api.onHistory((history) => {
      state.history = Array.isArray(history) ? history : [];
      renderHistory();
    });
    api.onProgress((p) => showProgress(p));
    api.onTransferFinished((info) => {
      hideProgress();
      UI.toast(info.message || (info.ok ? 'Dokončeno' : 'Chyba přenosu'), info.ok ? 'ok' : 'error', 3600);
      if (info.ok) {
        const activeTarget = Views.current() === 'device' ? 'device-drop-target' : Views.current() === 'received' ? 'received-list' : 'home-dropzone';
        UI.haptic('success', activeTarget);
      } else if (!info.cancelled) {
        UI.haptic('error', 'toast-host');
      }
      if (info.ok && info.incoming) {
        const s = getSettings();
        if (s.sound) UI.playChime();
        if (s.notify !== false && info.notify !== false) {
          api.showNotification({
            title: `Přijat soubor z ${info.peerName}`,
            body: info.fileName,
          });
        }
      }
    });
    api.onPrompt(handlePrompt);
    api.onStatus(({ message, error }) => UI.toast(message, error ? 'error' : 'info', 3000));
    api.onBrowserShare((bs) => renderBrowserShare(bs));
    if (api.onClipboardReceived) {
      api.onClipboardReceived((data) => {
        if (!data || !data.text) return;
        const preview = data.text.length > 56 ? `${data.text.slice(0, 56)}…` : data.text;
        UI.haptic('success', 'home-dropzone');
        if (data.autoCopied) {
          UI.toast(`Schránka od ${data.peerName} zkopírována: „${preview}“`, 'ok', 4200);
        } else {
          UI.toast(`Text od ${data.peerName}: „${preview}“`, 'info', 6500, {
            label: 'Zkopírovat',
            onClick: () => {
              UI.haptic('tap');
              api.writeClipboard(data.text);
              UI.toast('Text zkopírován do schránky', 'ok', 1800);
            },
          });
        }
      });
    }

    api.getState().then((initial) => {
      if (!initial) return;
      state.info = { ...state.info, ...initial.info };
      state.peers = initial.peers || [];
      knownPeerIds.clear();
      state.peers.forEach((p) => knownPeerIds.add(p.droprId));
      peersInitialized = true;
      state.nearby = initial.nearby || [];
      state.discoveredIds = new Set(initial.discoveredIds || []);
      state.history = initial.history || [];
      state.autoCopyClipboard = Boolean(initial.autoCopyClipboard);
      renderBrowserShare(initial.browserShare);
      emitStateUpdate();
    }).catch(() => {});
  } else {
    emitStateUpdate();
  }

  return {
    getState: () => state,
    isPeerOnline,
    extractDroppedPaths,
    sendFilesToPeer,
    startShareWithFile,
    refreshInfo: (patch) => {
      state.info = { ...state.info, ...patch };
      emitStateUpdate();
    },
  };
})();
