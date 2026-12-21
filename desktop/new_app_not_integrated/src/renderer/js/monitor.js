'use strict';

// Monitor sítě, real-time graf rychlosti a pokročilé systémy (throttle, benchmark, RTT probe, diagnostika, log)
const Monitor = (() => {
  const api = window.dropr;
  const $ = (id) => document.getElementById(id);

  let latestSnapshot = null;
  let windowSec = 60;
  let showRx = true;
  let showTx = true;
  let showSys = true;
  let logFilter = 'all';
  let hoverIdx = -1;
  let benchRunning = false;

  // Mini sparkline buffer pro plovoucí lištu přenosu
  const sparkSamples = [];
  const MAX_SPARK = 32;

  function formatDuration(sec) {
    const s = Math.max(0, Math.floor(sec || 0));
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const r = s % 60;
    if (h > 0) return `${h}h ${String(m).padStart(2, '0')}m`;
    if (m > 0) return `${m}m ${String(r).padStart(2, '0')}s`;
    return `${r}s`;
  }

  function formatEta(sec) {
    if (sec === null || sec === undefined || !Number.isFinite(sec)) return '–';
    if (sec < 60) return `zbývá ${sec} s`;
    const m = Math.floor(sec / 60);
    return `zbývá ${m}:${String(sec % 60).padStart(2, '0')}`;
  }

  function formatClock(ts) {
    const d = new Date(ts);
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}:${String(d.getSeconds()).padStart(2, '0')}`;
  }

  function pushTransferSample(bps, incoming) {
    sparkSamples.push({ bps: Math.max(0, Number(bps) || 0), incoming: Boolean(incoming) });
    if (sparkSamples.length > MAX_SPARK) sparkSamples.shift();
    drawSparkline();
  }

  function clearTransferSparkline() {
    sparkSamples.length = 0;
    drawSparkline();
  }

  function drawSparkline() {
    const canvas = $('transfer-sparkline');
    if (!canvas) return;
    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    const w = Math.max(120, Math.round(rect.width || 348));
    const h = Math.max(28, Math.round(rect.height || 36));
    if (canvas.width !== w * dpr || canvas.height !== h * dpr) {
      canvas.width = w * dpr;
      canvas.height = h * dpr;
    }
    const ctx = canvas.getContext('2d');
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);

    if (sparkSamples.length < 2) return;
    const maxVal = Math.max(1024 * 256, ...sparkSamples.map((s) => s.bps)) * 1.15;
    const lastIncoming = sparkSamples[sparkSamples.length - 1].incoming;
    const stroke = lastIncoming ? '#42b883' : '#6c9dc4';
    const fillTop = lastIncoming ? 'rgba(66, 184, 131, 0.28)' : 'rgba(108, 157, 196, 0.28)';

    const step = w / (MAX_SPARK - 1);
    const offset = MAX_SPARK - sparkSamples.length;

    ctx.beginPath();
    sparkSamples.forEach((s, i) => {
      const x = (offset + i) * step;
      const y = h - 4 - (s.bps / maxVal) * (h - 8);
      if (i === 0) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
    });
    ctx.strokeStyle = stroke;
    ctx.lineWidth = 1.8;
    ctx.lineJoin = 'round';
    ctx.lineCap = 'round';
    ctx.stroke();

    const grad = ctx.createLinearGradient(0, 0, 0, h);
    grad.addColorStop(0, fillTop);
    grad.addColorStop(1, 'rgba(0, 0, 0, 0)');
    ctx.lineTo((offset + sparkSamples.length - 1) * step, h);
    ctx.lineTo(offset * step, h);
    ctx.closePath();
    ctx.fillStyle = grad;
    ctx.fill();
  }

  function drawChart() {
    const canvas = $('monitor-chart');
    if (!canvas || !latestSnapshot) return;
    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    if (rect.width < 10 || rect.height < 10) return;
    const w = Math.round(rect.width);
    const h = Math.round(rect.height);
    if (canvas.width !== w * dpr || canvas.height !== h * dpr) {
      canvas.width = w * dpr;
      canvas.height = h * dpr;
    }

    const ctx = canvas.getContext('2d');
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);

    const padL = 62;
    const padR = 14;
    const padT = 16;
    const padB = 26;
    const plotW = Math.max(40, w - padL - padR);
    const plotH = Math.max(40, h - padT - padB);

    const all = latestSnapshot.samples || [];
    const data = all.slice(-windowSec);

    // Dynamická osa Y (vždy minimálně 1 MB/s pro čistý klidný graf)
    let maxVal = 1024 * 1024;
    for (const s of data) {
      if (showRx && s.rxBps > maxVal) maxVal = s.rxBps;
      if (showTx && s.txBps > maxVal) maxVal = s.txBps;
      if (showSys && latestSnapshot.sysCountersAvailable) {
        const sysMax = Math.max(s.sysRxBps || 0, s.sysTxBps || 0);
        if (sysMax > maxVal) maxVal = sysMax;
      }
    }
    maxVal = maxVal * 1.18;

    // Horizontální mřížka + popisky Y
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.06)';
    ctx.lineWidth = 1;
    ctx.fillStyle = 'rgba(154, 167, 178, 0.8)';
    ctx.font = '11px Consolas, "Cascadia Mono", monospace';
    ctx.textAlign = 'right';
    ctx.textBaseline = 'middle';

    const gridSteps = 4;
    for (let i = 0; i <= gridSteps; i++) {
      const frac = i / gridSteps;
      const y = padT + plotH * (1 - frac);
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(padL + plotW, y);
      ctx.stroke();
      const val = maxVal * frac;
      ctx.fillText(UI.formatSpeed(val).replace('.0 ', ' '), padL - 8, y);
    }

    // Popisky X
    ctx.textAlign = 'center';
    ctx.textBaseline = 'top';
    ctx.fillStyle = 'rgba(154, 167, 178, 0.65)';
    ctx.fillText(`-${windowSec} s`, padL + 16, padT + plotH + 8);
    ctx.fillText(`-${Math.round(windowSec / 2)} s`, padL + plotW / 2, padT + plotH + 8);
    ctx.fillText('nyní', padL + plotW - 14, padT + plotH + 8);

    // Linka limitu rychlosti (pokud je aktivní)
    const limit = latestSnapshot.throttleLimitBps || 0;
    if (limit > 0 && limit <= maxVal) {
      const yLim = padT + plotH * (1 - limit / maxVal);
      ctx.save();
      ctx.setLineDash([5, 5]);
      ctx.strokeStyle = 'rgba(201, 138, 75, 0.55)';
      ctx.beginPath();
      ctx.moveTo(padL, yLim);
      ctx.lineTo(padL + plotW, yLim);
      ctx.stroke();
      ctx.restore();
      ctx.fillStyle = 'rgba(224, 176, 125, 0.85)';
      ctx.textAlign = 'left';
      ctx.textBaseline = 'bottom';
      ctx.fillText(`Limit ${UI.formatSpeed(limit)}`, padL + 6, yLim - 3);
    }

    const totalSlots = windowSec;
    const offset = Math.max(0, totalSlots - data.length);
    const xAt = (i) => padL + ((offset + i) / Math.max(1, totalSlots - 1)) * plotW;
    const yAt = (v) => padT + plotH * (1 - Math.min(1, Math.max(0, v) / maxVal));

    const drawSeries = (getter, strokeColor, fillTopColor, dashed = false) => {
      if (data.length < 2) return;
      ctx.save();
      ctx.beginPath();
      data.forEach((s, i) => {
        const x = xAt(i);
        const y = yAt(getter(s));
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
      });
      if (dashed) ctx.setLineDash([4, 4]);
      ctx.strokeStyle = strokeColor;
      ctx.lineWidth = dashed ? 1.4 : 2.1;
      ctx.lineJoin = 'round';
      ctx.lineCap = 'round';
      ctx.stroke();

      if (!dashed && fillTopColor) {
        const grad = ctx.createLinearGradient(0, padT, 0, padT + plotH);
        grad.addColorStop(0, fillTopColor);
        grad.addColorStop(1, 'rgba(0, 0, 0, 0)');
        ctx.lineTo(xAt(data.length - 1), padT + plotH);
        ctx.lineTo(xAt(0), padT + plotH);
        ctx.closePath();
        ctx.fillStyle = grad;
        ctx.fill();
      }
      ctx.restore();
    };

    if (showSys && latestSnapshot.sysCountersAvailable) {
      drawSeries((s) => (s.sysRxBps || 0) + (s.sysTxBps || 0), 'rgba(154, 167, 178, 0.65)', null, true);
    }
    if (showTx) {
      drawSeries((s) => s.txBps, '#6c9dc4', 'rgba(108, 157, 196, 0.22)');
    }
    if (showRx) {
      drawSeries((s) => s.rxBps, '#42b883', 'rgba(66, 184, 131, 0.26)');
    }

    // Hover crosshair & tooltip
    const tip = $('monitor-tooltip');
    if (hoverIdx >= 0 && hoverIdx < data.length) {
      const s = data[hoverIdx];
      const hx = xAt(hoverIdx);
      ctx.save();
      ctx.strokeStyle = 'rgba(255, 255, 255, 0.22)';
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(hx, padT);
      ctx.lineTo(hx, padT + plotH);
      ctx.stroke();
      ctx.restore();

      if (showRx) {
        ctx.beginPath();
        ctx.arc(hx, yAt(s.rxBps), 4, 0, Math.PI * 2);
        ctx.fillStyle = '#42b883';
        ctx.fill();
      }
      if (showTx) {
        ctx.beginPath();
        ctx.arc(hx, yAt(s.txBps), 4, 0, Math.PI * 2);
        ctx.fillStyle = '#6c9dc4';
        ctx.fill();
      }

      if (tip) {
        const lines = [
          `<b>${formatClock(s.ts)}</b>`,
          `Příjem: ${UI.formatSpeed(s.rxBps)}`,
          `Odesílání: ${UI.formatSpeed(s.txBps)}`,
        ];
        if (latestSnapshot.sysCountersAvailable && s.sysRxBps !== null) {
          lines.push(`OS síť: ${UI.formatSpeed((s.sysRxBps || 0) + (s.sysTxBps || 0))}`);
        }
        tip.innerHTML = lines.join('<br>');
        tip.classList.remove('hidden');
      }
    } else if (tip) {
      tip.classList.add('hidden');
    }

    // Klidný nápis pokud ještě nejsou data
    if (data.length < 2) {
      ctx.fillStyle = 'rgba(154, 167, 178, 0.72)';
      ctx.font = '12.5px system-ui, -apple-system, sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText('Sbírám vzorky přenosové rychlosti…', padL + plotW / 2, padT + plotH / 2);
    }
  }

  function renderActiveTransfer(snap) {
    const card = $('mon-active-card');
    if (!card) return;
    const at = snap.activeTransfer;
    card.classList.toggle('hidden', !at);
    if (!at) return;

    const paused = Boolean(at.paused);
    const dir = paused ? 'Pozastaveno' : at.incoming ? 'Příjem' : 'Odesílání';
    const queue = at.queueTotal > 1 ? ` · ${at.queueIndex}/${at.queueTotal}` : '';
    $('mon-active-title').textContent = `${dir}: ${at.fileName} (${at.peerName})${queue}`;
    const pct = at.totalBytes > 0 ? Math.min(100, (at.transferredBytes / at.totalBytes) * 100) : 0;
    $('mon-active-bar').style.width = `${pct.toFixed(1)}%`;
    $('mon-active-meta-left').textContent = `${UI.formatBytes(at.transferredBytes)} / ${UI.formatBytes(at.totalBytes)} (${pct.toFixed(0)} %)`;
    $('mon-active-meta-right').textContent = paused ? 'Přenos je pozastaven' : `${UI.formatSpeed(at.bytesPerSecond)} · ${formatEta(at.etaSeconds)}`;
    const badge = $('mon-active-badge');
    badge.textContent = paused ? 'Pozastaveno' : at.resumed ? 'Navázáno' : UI.formatSpeed(at.bytesPerSecond);
    badge.className = paused ? 'mon-badge warn' : 'mon-badge ok';
    const pauseBtn = $('mon-active-pause');
    if (pauseBtn) {
      pauseBtn.dataset.paused = String(paused);
      pauseBtn.textContent = paused ? 'Pokračovat' : 'Pozastavit';
    }
  }

  function renderBenchmark(snap) {
    const b = snap.lastBenchmark;
    const box = $('mon-bench-results');
    if (!box) return;
    box.classList.toggle('hidden', !b);
    if (!b) return;

    $('mon-bench-speed').textContent = `${b.mbPerSec} MB/s`;
    $('mon-bench-mbps').textContent = `${b.mbps} Mbps`;
    $('mon-bench-rtt').textContent = `${b.avgRttMs} ms`;
    $('mon-bench-jitter').textContent = `${b.jitterMs} ms`;

    const maxRef = Math.max(b.mbPerSec, 150);
    $('mon-bench-bar-local').style.width = `${Math.min(100, (b.mbPerSec / maxRef) * 100).toFixed(1)}%`;
    $('mon-bench-val-local').textContent = `${b.mbPerSec} MB/s`;
    $('mon-bench-bar-wifi').style.width = `${Math.min(100, (85 / maxRef) * 100).toFixed(1)}%`;
    $('mon-bench-val-wifi').textContent = `~85 MB/s`;
  }

  function renderInterfacesAndPeers(snap) {
    const ifList = $('mon-interfaces');
    if (ifList) {
      const ifs = snap.interfaces || [];
      if (ifs.length === 0) {
        ifList.innerHTML = '<div class="row"><span class="row-text"><b>Žádné aktivní rozhraní</b><small>Připoj počítač k Wi-Fi nebo Ethernetu</small></span></div>';
      } else {
        ifList.replaceChildren(
          ...ifs.slice(0, 6).map((i) => {
            const row = document.createElement('div');
            row.className = 'row';
            const text = document.createElement('span');
            text.className = 'row-text';
            const b = document.createElement('b');
            b.textContent = `${i.name} · ${i.kind}`;
            const small = document.createElement('small');
            small.textContent = `${i.family}${i.mac && i.mac !== '–' ? ` · ${i.mac}` : ''}`;
            text.append(b, small);
            const val = document.createElement('span');
            val.className = 'value mono';
            val.textContent = i.address;
            row.append(text, val);
            return row;
          })
        );
      }
    }

    const peersList = $('mon-peers-probe');
    if (peersList) {
      const state = DroprApp.getState();
      const peers = state.peers || [];
      if (peers.length === 0) {
        peersList.innerHTML = '<div class="row"><span class="row-text"><b>Žádná spárovaná zařízení</b><small>Spáruj telefon a můžeš měřit odezvu (RTT)</small></span></div>';
      } else {
        const probes = snap.peerProbes || {};
        peersList.replaceChildren(
          ...peers.map((p) => {
            const row = document.createElement('div');
            row.className = 'row';
            const text = document.createElement('span');
            text.className = 'row-text';
            const b = document.createElement('b');
            b.textContent = p.name;
            const small = document.createElement('small');
            small.textContent = p.lastHost && p.lastPort > 0 ? `${p.lastHost}:${p.lastPort}` : 'Bez aktivní adresy';
            text.append(b, small);

            const actions = document.createElement('span');
            actions.className = 'row-actions';
            const probeKey = `${p.lastHost}:${p.lastPort}`;
            const pr = probes[probeKey];
            const badge = document.createElement('span');
            badge.className = pr ? (pr.ok ? 'mon-badge ok' : 'mon-badge err') : 'mon-badge';
            badge.textContent = pr ? (pr.ok ? `${pr.rttMs} ms` : pr.error || 'Offline') : 'Nezměřeno';

            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = 'pill-btn sm';
            btn.textContent = 'Ping';
            btn.disabled = !(p.lastHost && p.lastPort > 0);
            btn.addEventListener('click', async () => {
              if (!api) return;
              btn.disabled = true;
              btn.textContent = '…';
              await api.probePeer(p.lastHost, p.lastPort);
              btn.textContent = 'Ping';
              btn.disabled = false;
            });

            actions.append(badge, btn);
            row.append(text, actions);
            return row;
          })
        );
      }
    }
  }

  function renderRecentTransfers(snap) {
    const list = $('mon-recent');
    if (!list) return;
    const items = snap.recentTransfers || [];
    if (items.length === 0) {
      list.innerHTML = '<div class="row"><span class="row-text"><b>Zatím žádné dokončené přenosy v této relaci</b><small>Po odeslání nebo přijetí souboru se zde zobrazí rychlost a SHA-256</small></span></div>';
      return;
    }
    list.replaceChildren(
      ...items.slice(0, 6).map((t) => {
        const row = document.createElement('div');
        row.className = 'row';
        const text = document.createElement('span');
        text.className = 'row-text';
        const b = document.createElement('b');
        b.textContent = `${t.incoming ? '↓' : '↑'} ${t.fileName}`;
        const small = document.createElement('small');
        small.textContent = `${t.peerName} · ${UI.formatBytes(t.sizeBytes)} · ${(t.durationMs / 1000).toFixed(1)} s · ${UI.formatSpeed(t.avgBytesPerSecond)}`;
        text.append(b, small);

        const badge = document.createElement('span');
        if (t.ok) {
          badge.className = 'mon-badge ok';
          badge.textContent = t.sha256 ? 'SHA-256 OK' : 'Hotovo';
        } else if (t.cancelled) {
          badge.className = 'mon-badge warn';
          badge.textContent = 'Zrušeno';
        } else {
          badge.className = 'mon-badge err';
          badge.textContent = 'Chyba';
        }
        row.append(text, badge);
        return row;
      })
    );
  }

  function renderLogs(snap) {
    const host = $('mon-logs');
    if (!host) return;
    const all = snap.logs || [];
    const filtered = logFilter === 'all' ? all : all.filter((l) => l.category === logFilter);
    if (filtered.length === 0) {
      host.innerHTML = '<div class="row"><span class="row-text"><small>Žádné záznamy pro vybraný filtr.</small></span></div>';
      return;
    }
    const labels = { system: 'systém', network: 'síť', transfer: 'přenos', error: 'chyba' };
    host.replaceChildren(
      ...filtered.slice(0, 40).map((l) => {
        const row = document.createElement('div');
        row.className = 'mon-log-row';
        const time = document.createElement('span');
        time.className = 'mon-log-time';
        time.textContent = formatClock(l.ts);
        const cat = document.createElement('span');
        cat.className = `mon-log-cat ${l.category}`;
        cat.textContent = labels[l.category] || l.category;
        const msg = document.createElement('span');
        msg.className = 'mon-log-msg';
        msg.textContent = l.message;
        row.append(time, cat, msg);
        return row;
      })
    );
  }

  function render(snap) {
    if (!snap) return;
    latestSnapshot = snap;

    const sysToggle = $('mon-toggle-sys');
    if (sysToggle) sysToggle.classList.toggle('hidden', !snap.sysCountersAvailable);

    const kpiRx = $('mon-kpi-rx');
    if (kpiRx) {
      kpiRx.textContent = UI.formatSpeed(snap.currentRxBps);
      $('mon-kpi-tx').textContent = UI.formatSpeed(snap.currentTxBps);
      $('mon-kpi-peak').textContent = UI.formatSpeed(Math.max(snap.peakRxBps, snap.peakTxBps));
      $('mon-kpi-peak-sub').textContent = `↓ ${UI.formatSpeed(snap.peakRxBps)} · ↑ ${UI.formatSpeed(snap.peakTxBps)}`;
      $('mon-kpi-total').textContent = UI.formatBytes((snap.totalRxBytes || 0) + (snap.totalTxBytes || 0));
      $('mon-kpi-total-sub').textContent = `↓ ${UI.formatBytes(snap.totalRxBytes)} · ↑ ${UI.formatBytes(snap.totalTxBytes)}`;
      $('mon-kpi-sha').textContent = `${snap.verifiedCount || 0} / ${snap.completedCount || 0}`;
      $('mon-kpi-sha-sub').textContent = snap.failedCount > 0 ? `${snap.failedCount} chyb` : 'Bez chyb integrity';
      $('mon-kpi-uptime').textContent = formatDuration(snap.uptimeSec);
      const rssMb = snap.system ? (snap.system.rssBytes / (1024 * 1024)).toFixed(0) : '–';
      $('mon-kpi-uptime-sub').textContent = `Paměť ${rssMb} MB`;
    }

    // Aktivní stav tlačítka limitu rychlosti
    const limit = snap.throttleLimitBps || 0;
    document.querySelectorAll('#mon-throttle button').forEach((b) => {
      b.setAttribute('aria-checked', String(Number(b.dataset.bps) === limit));
    });

    // Diagnostika protokolu
    const info = DroprApp.getState().info || {};
    if ($('mon-diag-port')) {
      $('mon-diag-port').textContent = info.port > 0 ? `${info.localIp}:${info.port}` : '–';
      $('mon-diag-fp').textContent = UI.shortFp(info.fingerprintHex);
      $('mon-diag-mem').textContent = snap.system
        ? `${(snap.system.rssBytes / (1024 * 1024)).toFixed(1)} MB / ${(snap.system.osUsedMem / (1024 ** 3)).toFixed(1)} GB OS`
        : '–';
    }

    renderActiveTransfer(snap);
    renderBenchmark(snap);
    renderInterfacesAndPeers(snap);
    renderRecentTransfers(snap);
    renderLogs(snap);

    if (Views.current() === 'monitor') drawChart();
  }

  function bindEvents() {
    const canvas = $('monitor-chart');
    if (canvas) {
      canvas.addEventListener('pointermove', (e) => {
        if (!latestSnapshot) return;
        const rect = canvas.getBoundingClientRect();
        const data = (latestSnapshot.samples || []).slice(-windowSec);
        if (data.length === 0) return;
        const padL = 62;
        const padR = 14;
        const plotW = Math.max(40, rect.width - padL - padR);
        const relX = e.clientX - rect.left - padL;
        if (relX < 0 || relX > plotW) {
          hoverIdx = -1;
        } else {
          const offset = Math.max(0, windowSec - data.length);
          const slot = Math.round((relX / plotW) * Math.max(1, windowSec - 1));
          const idx = slot - offset;
          hoverIdx = idx >= 0 && idx < data.length ? idx : -1;
        }
        drawChart();
      });
      canvas.addEventListener('pointerleave', () => {
        hoverIdx = -1;
        drawChart();
      });
    }

    document.querySelectorAll('#mon-window button').forEach((btn) => {
      btn.addEventListener('click', () => {
        windowSec = Number(btn.dataset.sec) || 60;
        document.querySelectorAll('#mon-window button').forEach((b) =>
          b.setAttribute('aria-checked', String(b === btn))
        );
        drawChart();
      });
    });

    const toggleSeries = (id, fn) => {
      const el = $(id);
      if (!el) return;
      el.addEventListener('click', () => {
        const next = fn();
        el.classList.toggle('active', next);
        drawChart();
      });
    };
    toggleSeries('mon-toggle-rx', () => (showRx = !showRx));
    toggleSeries('mon-toggle-tx', () => (showTx = !showTx));
    toggleSeries('mon-toggle-sys', () => (showSys = !showSys));

    document.querySelectorAll('#mon-throttle button').forEach((btn) => {
      btn.addEventListener('click', async () => {
        if (!api) return;
        const bps = Number(btn.dataset.bps) || 0;
        const res = await api.setThrottleLimit(bps);
        if (res && res.snapshot) render(res.snapshot);
        UI.toast(bps > 0 ? `Limit rychlosti: ${Math.round(bps / (1024 * 1024))} MB/s` : 'Limit rychlosti vypnut', 'info', 1800);
      });
    });

    const benchBtn = $('mon-run-bench');
    if (benchBtn) {
      benchBtn.addEventListener('click', async () => {
        if (!api || benchRunning) return;
        benchRunning = true;
        benchBtn.disabled = true;
        benchBtn.textContent = 'Měřím…';
        try {
          const res = await api.runBenchmark({ payloadBytes: 16 * 1024 * 1024 });
          if (!res || !res.ok) UI.toast(res && res.error ? res.error : 'Test selhal.', 'error');
          else UI.toast(`Propustnost: ${res.result.mbPerSec} MB/s · RTT ${res.result.avgRttMs} ms`, 'ok', 2800);
        } finally {
          benchRunning = false;
          benchBtn.disabled = false;
          benchBtn.textContent = 'Spustit test';
        }
      });
    }

    const clearBtn = $('mon-clear-stats');
    if (clearBtn) {
      clearBtn.addEventListener('click', async () => {
        if (!api) return;
        const snap = await api.clearMonitorStats();
        render(snap);
        UI.toast('Statistiky vynulovány', 'info', 1600);
      });
    }

    const activePauseBtn = $('mon-active-pause');
    if (activePauseBtn) {
      activePauseBtn.addEventListener('click', async () => {
        if (!api) return;
        UI.tactileBump(activePauseBtn, true);
        const isPaused = activePauseBtn.dataset.paused === 'true';
        if (isPaused) await api.resumeTransfer();
        else await api.pauseTransfer();
      });
    }

    const expCsv = $('mon-export-csv');
    if (expCsv) {
      expCsv.addEventListener('click', async () => {
        if (!api) return;
        const res = await api.exportMonitorLog('csv');
        if (res && res.ok) UI.toast('Protokol CSV uložen', 'ok', 2200);
      });
    }

    const expJson = $('mon-export-json');
    if (expJson) {
      expJson.addEventListener('click', async () => {
        if (!api) return;
        const res = await api.exportMonitorLog('json');
        if (res && res.ok) UI.toast('Snapshot JSON uložen', 'ok', 2200);
      });
    }

    document.querySelectorAll('#mon-log-filter button').forEach((btn) => {
      btn.addEventListener('click', () => {
        logFilter = btn.dataset.cat || 'all';
        document.querySelectorAll('#mon-log-filter button').forEach((b) =>
          b.setAttribute('aria-checked', String(b === btn))
        );
        if (latestSnapshot) renderLogs(latestSnapshot);
      });
    });

    document.addEventListener('view:change', (e) => {
      if (e.detail.name === 'monitor') {
        requestAnimationFrame(() => drawChart());
        if (api) api.getMonitorSnapshot().then(render).catch(() => {});
      }
    });

    document.addEventListener('dropr:state', () => {
      if (latestSnapshot && Views.current() === 'monitor') {
        renderInterfacesAndPeers(latestSnapshot);
      }
    });

    window.addEventListener('resize', () => {
      if (Views.current() === 'monitor') drawChart();
      drawSparkline();
    });
  }

  bindEvents();

  if (api) {
    api.onTelemetry(render);
    api.getMonitorSnapshot().then(render).catch(() => {});
  }

  return {
    render,
    pushTransferSample,
    clearTransferSparkline,
    formatEta,
  };
})();
