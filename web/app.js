/* AegisLock v2.0 — Live Multi-Device Command Center, Street Map & Phone Simulator */
(() => {
  const OWNER_PIN = "1234";
  let devicesMap = {};
  let activeDeviceId = "dev-aegis-01";
  let pinBuffer = "";
  let audioEnabled = true;
  let audioCtx = null;
  let sirenTimer = null;
  let mapPhase = 0;
  let mapMode = "street"; // "street" (Leaflet) or "tactical" (Canvas)

  // Leaflet state
  let lMap = null;
  let lMarker = null;
  let lTrail = null;
  let lCircle = null;
  let lAccuracy = null;

  const $ = (id) => document.getElementById(id);
  const currentDevice = () => devicesMap[activeDeviceId] || Object.values(devicesMap)[0] || null;

  // ---------- Forensic Canvas Image Generator ----------
  function generateForensicFrame(reason, dev) {
    const c = document.createElement("canvas");
    c.width = 480;
    c.height = 300;
    const ctx = c.getContext("2d");

    const grad = ctx.createRadialGradient(240, 125, 18, 240, 150, 260);
    grad.addColorStop(0, "#1e293b");
    grad.addColorStop(1, "#020617");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 480, 300);

    // Subtle scanlines
    ctx.fillStyle = "rgba(255,255,255,0.025)";
    for (let y = 0; y < 300; y += 6) ctx.fillRect(0, y, 480, 1);

    // Stylized silhouette & biometric reticle
    ctx.fillStyle = "#334155";
    ctx.beginPath();
    ctx.arc(240, 118, 42, 0, Math.PI * 2);
    ctx.fill();
    ctx.beginPath();
    ctx.ellipse(240, 248, 86, 82, 0, Math.PI, Math.PI * 2);
    ctx.fill();

    ctx.strokeStyle = "rgba(239,68,68,0.85)";
    ctx.lineWidth = 2;
    ctx.setLineDash([7, 5]);
    ctx.beginPath();
    ctx.arc(240, 118, 52, 0, Math.PI * 2);
    ctx.stroke();
    ctx.setLineDash([]);

    // Top bar stamp
    ctx.fillStyle = "rgba(0,0,0,0.68)";
    ctx.fillRect(0, 0, 480, 34);
    ctx.fillStyle = "#ef4444";
    ctx.beginPath(); ctx.arc(18, 17, 5, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = "#f8fafc";
    ctx.font = "700 12px monospace";
    ctx.fillText(`REC · ${reason} · FRONT CAM`, 30, 21);

    // Bottom forensic metadata watermark
    ctx.fillStyle = "rgba(0,0,0,0.75)";
    ctx.fillRect(0, 246, 480, 54);
    ctx.fillStyle = "#6ee7b7";
    ctx.font = "600 11px monospace";
    ctx.fillText(`IMEI ${dev.imei} | ${dev.location.lat.toFixed(5)}, ${dev.location.lng.toFixed(5)} | BAT ${dev.battery}%`, 14, 267);
    ctx.fillStyle = "#cbd5e1";
    ctx.fillText(`${new Date().toISOString()} | ${dev.location.address}`, 14, 286);

    return c.toDataURL("image/png");
  }

  // ---------- API ----------
  async function sendCommand(type, params = {}) {
    const dev = currentDevice();
    if (!dev) return;
    try {
      const res = await fetch(`/api/devices/${dev.id}/commands`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ type, params }),
      });
      const data = await res.json();
      if (data.device) {
        devicesMap[data.device.id] = data.device;
        renderAll();
      }
      return data;
    } catch (e) {
      console.error("Command failed:", e);
    }
  }

  async function refreshEvidence() {
    const dev = currentDevice();
    if (!dev) return;
    try {
      const res = await fetch(`/api/devices/${dev.id}/evidence`);
      const rep = await res.json();
      if (rep.integrityHashSha256) {
        $("evHashValue").textContent = rep.integrityHashSha256;
      }
    } catch {}
  }

  function formatTimeShort(iso) {
    if (!iso) return "--:--";
    return new Date(iso).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" });
  }

  function escapeHtml(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  function toastOnPhone(msg) {
    const el = $("phoneToast");
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(toastOnPhone._t);
    toastOnPhone._t = setTimeout(() => el.classList.add("hidden"), 2800);
  }

  function shakePhone() {
    const f = $("phoneFrame");
    f.classList.remove("shake");
    void f.offsetWidth;
    f.classList.add("shake");
  }

  // ---------- Web Audio Siren ----------
  function ensureAudio() {
    if (!audioCtx) {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (AC) audioCtx = new AC();
    }
    if (audioCtx && audioCtx.state === "suspended") audioCtx.resume().catch(() => {});
  }

  function syncSirenAudio(active) {
    if (!active || !audioEnabled) {
      if (sirenTimer) { clearInterval(sirenTimer); sirenTimer = null; }
      return;
    }
    if (sirenTimer) return;
    ensureAudio();
    const chirp = () => {
      const dev = currentDevice();
      if (!audioCtx || !audioEnabled || !dev?.sirenActive) return;
      const osc = audioCtx.createOscillator();
      const gain = audioCtx.createGain();
      osc.type = "sawtooth";
      const now = audioCtx.currentTime;
      osc.frequency.setValueAtTime(740, now);
      osc.frequency.linearRampToValueAtTime(1280, now + 0.35);
      osc.frequency.linearRampToValueAtTime(740, now + 0.7);
      gain.gain.setValueAtTime(0.055, now);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.75);
      osc.connect(gain); gain.connect(audioCtx.destination);
      osc.start(now); osc.stop(now + 0.76);
    };
    chirp();
    sirenTimer = setInterval(chirp, 820);
  }

  // ---------- Real-Time SSE ----------
  function connectStream() {
    const es = new EventSource("/api/stream");
    es.addEventListener("init", (e) => {
      const payload = JSON.parse(e.data);
      devicesMap = {};
      (payload.devices || []).forEach((d) => { devicesMap[d.id] = d; });
      if (!devicesMap[activeDeviceId]) activeDeviceId = Object.keys(devicesMap)[0];
      setConn(true);
      initLeafletIfAvailable();
      renderAll();
    });
    es.addEventListener("device_update", (e) => {
      const { device } = JSON.parse(e.data);
      if (device) {
        devicesMap[device.id] = device;
        renderAll();
      }
    });
    es.addEventListener("device_added", (e) => {
      const { device } = JSON.parse(e.data);
      if (device) {
        devicesMap[device.id] = device;
        renderAll();
      }
    });
    es.onerror = () => setConn(false);
    es.onopen = () => setConn(true);
  }

  function setConn(ok) {
    $("connPill").classList.toggle("offline", !ok);
    $("connText").textContent = ok ? "LIVE SYNC" : "RECONNECTING";
  }

  // ---------- Leaflet Real Street Map ----------
  function initLeafletIfAvailable() {
    if (lMap) return;
    if (typeof window.L === "undefined") {
      setMapMode("tactical");
      return;
    }
    const dev = currentDevice();
    const start = dev ? [dev.location.lat, dev.location.lng] : [18.5204, 73.8567];
    try {
      lMap = L.map("leafletMap", { zoomControl: false, attributionControl: false }).setView(start, 14);
      L.control.zoom({ position: "bottomleft" }).addTo(lMap);
      const tiles = L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", { maxZoom: 19 });
      let tileFailed = false;
      tiles.on("tileerror", () => {
        if (!tileFailed) {
          tileFailed = true;
          // Graceful fallback to built-in crisp tactical canvas if network blocks tiles
          setMapMode("tactical");
        }
      });
      tiles.addTo(lMap);

      lMap.on("click", (ev) => {
        sendCommand("SET_LOCATION", {
          lat: Number(ev.latlng.lat.toFixed(5)),
          lng: Number(ev.latlng.lng.toFixed(5)),
          address: `Pinned (${ev.latlng.lat.toFixed(4)}, ${ev.latlng.lng.toFixed(4)})`,
        });
      });

      const icon = L.divIcon({
        className: "",
        html: `<div class="aegis-marker-pulse" style="color:#10b981"><span class="ring"></span><span class="core"></span></div>`,
        iconSize: [22, 22],
        iconAnchor: [11, 11],
      });
      lMarker = L.marker(start, { icon }).addTo(lMap);
      lTrail = L.polyline([], { color: "#10b981", weight: 3.5, opacity: 0.9 }).addTo(lMap);
      lCircle = L.circle(start, { radius: 650, color: "#3b82f6", weight: 1.5, dashArray: "6 6", fillColor: "#3b82f6", fillOpacity: 0.08 }).addTo(lMap);
      lAccuracy = L.circle(start, { radius: 24, color: "#10b981", weight: 1, fillOpacity: 0.14 }).addTo(lMap);
    } catch {
      setMapMode("tactical");
    }
  }

  function updateLeaflet() {
    const dev = currentDevice();
    if (!lMap || !dev || mapMode !== "street") return;
    const pos = [dev.location.lat, dev.location.lng];
    const color = dev.sirenActive || !dev.simPresent ? "#ef4444" : (dev.fakeShutdown ? "#f59e0b" : "#10b981");
    lMarker.setLatLng(pos);
    lMarker.setIcon(L.divIcon({
      className: "",
      html: `<div class="aegis-marker-pulse" style="color:${color}"><span class="ring"></span><span class="core"></span></div>`,
      iconSize: [22, 22],
      iconAnchor: [11, 11],
    }));
    const pts = (dev.trail || []).map((t) => [t.lat, t.lng]);
    lTrail.setLatLngs(pts).setStyle({ color });
    lAccuracy.setLatLng(pos).setRadius(Math.max(18, (dev.location.accuracy || 5) * 4)).setStyle({ color });

    const gf = dev.geofence || {};
    if (gf.enabled) {
      lCircle.setLatLng([gf.lat, gf.lng]).setRadius(gf.radiusMeters || 650);
      if (!lMap.hasLayer(lCircle)) lCircle.addTo(lMap);
    } else if (lMap.hasLayer(lCircle)) {
      lMap.removeLayer(lCircle);
    }
    lMap.panTo(pos, { animate: true, duration: 0.6 });
  }

  function setMapMode(mode) {
    mapMode = mode;
    $("btnMapStreet").classList.toggle("active", mode === "street");
    $("btnMapTactical").classList.toggle("active", mode === "tactical");
    $("leafletMap").classList.toggle("hidden", mode !== "street");
    $("tacticalMap").classList.toggle("hidden", mode !== "tactical");
    if (mode === "street" && lMap) {
      setTimeout(() => { lMap.invalidateSize(); updateLeaflet(); }, 80);
    }
  }

  // ---------- Tactical Canvas Fallback Map ----------
  function latLngToXY(lat, lng, w, h) {
    const minLat = 18.514, maxLat = 18.554, minLng = 73.838, maxLng = 73.874;
    const px = 56, py = 44;
    return {
      x: px + ((lng - minLng) / (maxLng - minLng)) * (w - px * 2),
      y: h - py - ((lat - minLat) / (maxLat - minLat)) * (h - py * 2),
    };
  }

  function drawTactical() {
    const dev = currentDevice();
    if (!dev || mapMode !== "tactical") return;
    const canvas = $("tacticalMap");
    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    const w = Math.max(360, Math.round(rect.width));
    const h = Math.max(260, Math.round(rect.height));
    if (canvas.width !== w * dpr || canvas.height !== h * dpr) { canvas.width = w * dpr; canvas.height = h * dpr; }
    const ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = "#081120"; ctx.fillRect(0, 0, w, h);

    ctx.strokeStyle = "rgba(148,163,184,0.08)"; ctx.lineWidth = 1;
    for (let x = 0; x < w; x += 48) { ctx.beginPath(); ctx.moveTo(x, 0); ctx.lineTo(x, h); ctx.stroke(); }
    for (let y = 0; y < h; y += 48) { ctx.beginPath(); ctx.moveTo(0, y); ctx.lineTo(w, y); ctx.stroke(); }

    ctx.strokeStyle = "rgba(14,165,233,0.16)"; ctx.lineWidth = 14; ctx.lineCap = "round";
    ctx.beginPath(); ctx.moveTo(0, h * 0.78); ctx.bezierCurveTo(w * 0.3, h * 0.65, w * 0.62, h * 0.42, w, h * 0.34); ctx.stroke();

    const gf = dev.geofence;
    if (gf?.enabled) {
      const gp = latLngToXY(gf.lat, gf.lng, w, h);
      const rad = Math.max(28, Math.min(130, (gf.radiusMeters || 650) / 11));
      ctx.fillStyle = "rgba(59,130,246,0.08)"; ctx.strokeStyle = "rgba(59,130,246,0.45)";
      ctx.setLineDash([6, 6]); ctx.lineWidth = 1.5;
      ctx.beginPath(); ctx.arc(gp.x, gp.y, rad, 0, Math.PI * 2); ctx.fill(); ctx.stroke(); ctx.setLineDash([]);
    }

    const trail = dev.trail || [];
    if (trail.length > 1) {
      ctx.strokeStyle = dev.fakeShutdown ? "#f59e0b" : "#10b981"; ctx.lineWidth = 3;
      ctx.beginPath();
      trail.forEach((pt, i) => {
        const p = latLngToXY(pt.lat, pt.lng, w, h);
        if (i === 0) ctx.moveTo(p.x, p.y); else ctx.lineTo(p.x, p.y);
      });
      ctx.stroke();
    }

    const cur = latLngToXY(dev.location.lat, dev.location.lng, w, h);
    const pulse = (mapPhase % 60) / 60;
    const rgb = dev.sirenActive || !dev.simPresent ? "239,68,68" : (dev.fakeShutdown ? "245,158,11" : "16,185,129");
    ctx.fillStyle = `rgba(${rgb}, ${(1 - pulse) * 0.36})`;
    ctx.beginPath(); ctx.arc(cur.x, cur.y, 12 + pulse * 34, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = `rgb(${rgb})`;
    ctx.beginPath(); ctx.arc(cur.x, cur.y, 8, 0, Math.PI * 2); ctx.fill();
    ctx.strokeStyle = "#fff"; ctx.lineWidth = 2.2; ctx.stroke();
  }

  function animateLoop() {
    mapPhase += 1;
    drawTactical();
    requestAnimationFrame(animateLoop);
  }

  // ---------- Rendering ----------
  function renderAll() {
    renderFleetBar();
    const dev = currentDevice();
    if (!dev) return;
    renderKPIs(dev);
    renderBanner(dev);
    renderPhone(dev);
    renderEvents(dev);
    renderSnapshots(dev);
    renderEvidence(dev);
    updateLeaflet();
    syncSirenAudio(dev.sirenActive);
  }

  function renderFleetBar() {
    const list = Object.values(devicesMap);
    const alerts = list.filter((d) => d.sirenActive || d.fakeShutdown || !d.simPresent).length;
    $("fleetSummaryText").textContent = `${list.length} device${list.length === 1 ? "" : "s"} · ${alerts} active alert${alerts === 1 ? "" : "s"}`;
    $("fleetPills").innerHTML = list.map((d) => {
      const isAlert = d.sirenActive || d.fakeShutdown || !d.simPresent;
      return `<button class="fleet-pill ${d.id === activeDeviceId ? "active" : ""}" data-dev="${d.id}">
        <span class="fleet-dot ${isAlert ? "alert" : ""}"></span>${escapeHtml(d.name)}
      </button>`;
    }).join("");
    $("fleetPills").querySelectorAll(".fleet-pill").forEach((btn) => {
      btn.addEventListener("click", () => {
        activeDeviceId = btn.dataset.dev;
        pinBuffer = "";
        renderAll();
      });
    });
  }

  function renderKPIs(dev) {
    const threats = (dev.failedUnlockCount || 0) + (dev.airplaneBlockedCount || 0) + (dev.simPresent ? 0 : 1);
    $("kpiShield").textContent = dev.fakeShutdown ? "STEALTH ON" : (dev.sirenActive ? "SIREN ON" : (dev.locked ? "LOCKED" : "ARMED"));
    $("kpiShield").style.color = dev.sirenActive ? "#fca5a5" : (dev.fakeShutdown ? "#fcd34d" : "#6ee7b7");
    $("kpiShieldMeta").textContent = dev.fakeShutdown ? "Dark screen trap · GPS live" : "Power & Quick Settings Guarded";
    $("kpiBattery").textContent = `${dev.battery}%`;
    $("kpiBattery").style.color = dev.battery <= 15 ? "#fca5a5" : "#eef2ff";
    $("kpiSurvivalMeta").textContent = `~${dev.estimatedSurvivalHours}h ${dev.survivalMode ? "(Survival Mode)" : "tracking window"}`;
    $("kpiAccuracy").textContent = `±${Number(dev.location.accuracy).toFixed(1)}m`;
    $("kpiCoords").textContent = `${dev.location.lat.toFixed(4)}, ${dev.location.lng.toFixed(4)}`;
    $("kpiThreats").textContent = String(threats);
    $("kpiThreatsMeta").textContent = `${dev.failedUnlockCount} PIN · ${dev.airplaneBlockedCount} toggle · ${dev.simPresent ? "SIM OK" : "SIM OUT"}`;
    $("deviceIdChip").textContent = `IMEI ${dev.imei}`;
    $("mapLocationLabel").textContent = `${dev.location.address} · ${dev.networkType} · Click map to move pin`;
    $("hudSpeed").textContent = `${Math.round(dev.location.speed || 0)} km/h`;
    $("hudHeading").textContent = `HDG ${Math.round(dev.location.heading || 0)}°`;
    $("hudUpdated").textContent = formatTimeShort(dev.location.updatedAt);
    $("hudGeofenceLabel").textContent = `Safe Zone: ${dev.geofence?.enabled ? (dev.geofence.radiusMeters || 650) + "m" : "OFF"}`;
    $("hudStealthRow").classList.toggle("hidden", !dev.fakeShutdown);

    $("gfEnabledToggle").checked = !!dev.geofence?.enabled;
    $("gfRadiusSlider").value = dev.geofence?.radiusMeters || 650;
    $("gfRadiusVal").textContent = `${dev.geofence?.radiusMeters || 650}m`;

    $("simMoveChip").textContent = dev.stealthMoving ? "MOVING LIVE" : "STATIONARY";
    $("simMoveChip").classList.toggle("moving", !!dev.stealthMoving);
    $("btnSimMove").textContent = dev.stealthMoving ? "Pause Theft Run" : "Simulate Theft Run";

    $("btnSiren").classList.toggle("active", !!dev.sirenActive);
    $("btnFakeOff").classList.toggle("active", !!dev.fakeShutdown);
    $("btnSurvival").classList.toggle("active", !!dev.survivalMode);
    $("btnLock").classList.toggle("active", !!dev.locked);
    $("evtCountBadge").textContent = String(dev.events.length);
    if (dev.smsHistory?.length) $("smsLastStatus").textContent = dev.smsHistory[0].status;
  }

  function renderBanner(dev) {
    const banner = $("alertBanner");
    if (dev.sirenActive) {
      banner.classList.remove("hidden");
      $("alertBannerTitle").textContent = `SIREN ACTIVE · ${dev.name}`;
      $("alertBannerText").textContent = "Alarm overriding silent mode at 100% volume.";
      $("alertBannerBtn").textContent = "Stop Siren";
      $("alertBannerBtn").onclick = () => sendCommand("SIREN_OFF");
    } else if (!dev.simPresent) {
      banner.classList.remove("hidden");
      $("alertBannerTitle").textContent = `SIM REMOVED · ${dev.name}`;
      $("alertBannerText").textContent = "eSIM backup & SMS offline fallback engaged.";
      $("alertBannerBtn").textContent = "Restore SIM";
      $("alertBannerBtn").onclick = () => sendCommand("SIMULATE_SIM_SWAP");
    } else if (dev.fakeShutdown) {
      banner.classList.remove("hidden");
      $("alertBannerTitle").textContent = `FAKE SHUTDOWN ACTIVE · ${dev.name}`;
      $("alertBannerText").textContent = "Thief sees a dead screen while GPS streams silently.";
      $("alertBannerBtn").textContent = "Wake Screen";
      $("alertBannerBtn").onclick = () => sendCommand("FAKE_SHUTDOWN_OFF");
    } else {
      banner.classList.add("hidden");
    }
  }

  function renderPhone(dev) {
    $("simDeviceName").textContent = `${dev.name} · Preview`;
    $("phoneBatBadge").textContent = `${dev.battery}%`;
    $("phoneSimBadge").textContent = dev.simPresent ? dev.networkType : "NO SIM";
    $("screenLock").classList.toggle("hidden", !dev.locked);
    $("screenApp").classList.toggle("hidden", !!dev.locked);
    $("sirenOverlay").classList.toggle("hidden", !dev.sirenActive);
    $("stealthExternalBadge").classList.toggle("hidden", !dev.fakeShutdown);

    const hasLost = !!(dev.lostModeMessage && dev.lostModeMessage.trim());
    $("phoneLostBanner").classList.toggle("hidden", !hasLost);
    $("phoneLostText").textContent = dev.lostModeMessage || "";
    $("phoneLostContact").textContent = dev.lostModeContact ? `Call: ${dev.lostModeContact}` : "";

    const fs = $("fakeShutdownOverlay");
    if (dev.fakeShutdown) fs.classList.remove("hidden");
    else { fs.classList.add("hidden"); $("fsAnim").classList.remove("hidden"); $("fsDark").classList.add("hidden"); }

    $("simTogglePower").checked = !!dev.blockPowerMenu;
    $("simToggleQS").checked = !!dev.blockQuickSettings;
    $("simToggleSilent").checked = !!dev.silentOverride;
    $("simToggleSurvival").checked = !!dev.survivalMode;
    $("simTierLabel").textContent = `Tier: ${String(dev.enrollmentTier || "").replaceAll("_", " ").toUpperCase()}`;
    $("simPairingFooter").textContent = `PAIR CODE: ${dev.pairingCode || "AEGIS-01"}`;
  }

  function eventMarkup(e) {
    return `<div class="event-item"><span class="evt-dot ${e.severity || "info"}"></span><div><div class="evt-title">${escapeHtml(e.title)}</div><div class="evt-detail">${escapeHtml(e.detail)}</div></div><div class="evt-time">${formatTimeShort(e.timestamp)}</div></div>`;
  }

  function renderEvents(dev) {
    const all = dev.events || [];
    $("compactEventList").innerHTML = all.slice(0, 5).map(eventMarkup).join("");
    const filter = $("eventFilter").value;
    const filtered = filter === "ALL" ? all : all.filter((e) => e.severity === filter);
    $("fullEventList").innerHTML = filtered.length ? filtered.map(eventMarkup).join("") : `<div class="evt-detail" style="padding:12px;">No events match this filter.</div>`;
  }

  function renderSnapshots(dev) {
    const snaps = dev.intruderSnapshots || [];
    const grid = $("snapshotGrid");
    if (!snaps.length) {
      grid.innerHTML = `<div class="card-sub">No forensic captures yet. Trigger a wrong PIN, Power Off attempt, SIM removal, or click <strong>+ Capture Now</strong>.</div>`;
      return;
    }
    grid.innerHTML = snaps.map((s) => {
      const img = s.imageData || generateForensicFrame(s.reason, dev);
      return `<div class="snap-card">
        <div class="snap-frame"><img src="${img}" alt="Forensic capture" /></div>
        <div class="snap-body">
          <strong>${escapeHtml(s.reason)}</strong>
          <small>${escapeHtml(s.note)}</small>
          <small class="mono">SHA-256: ${escapeHtml(s.sha256 || "VERIFIED")}</small>
          <small class="mono">${s.lat.toFixed(4)}, ${s.lng.toFixed(4)} · ${formatTimeShort(s.timestamp)}</small>
        </div>
      </div>`;
    }).join("");
  }

  function renderEvidence(dev) {
    $("evCaseId").textContent = `AEGIS-CASE-${dev.shareToken}`;
    $("evGenerated").textContent = `${dev.name} · Last sync ${new Date(dev.lastSeen).toLocaleString()}`;
    $("evMetaGrid").innerHTML = [
      ["Device", dev.name],
      ["IMEI", dev.imei],
      ["Enrollment Tier", String(dev.enrollmentTier).replaceAll("_", " ").toUpperCase()],
      ["SIM / Battery", `${dev.simPresent ? dev.simCarrier : "SIM REMOVED"} · ${dev.battery}%`],
    ].map(([k, v]) => `<div class="ev-meta-box"><span>${k}</span><strong>${escapeHtml(v)}</strong></div>`).join("");

    $("evTrailTable").querySelector("tbody").innerHTML = (dev.trail || []).slice().reverse().map((t, i) => `
      <tr><td>${i + 1}</td><td class="mono">${formatTimeShort(t.timestamp)}</td><td class="mono">${t.lat.toFixed(5)}, ${t.lng.toFixed(5)}</td><td>±${Number(t.accuracy).toFixed(1)}m</td><td>${Math.round(t.speed || 0)} km/h</td><td>${escapeHtml(t.note || "")}</td></tr>
    `).join("");

    $("evEventsTable").querySelector("tbody").innerHTML = (dev.events || []).slice(0, 18).map((e) => `
      <tr><td><strong style="text-transform:uppercase">${escapeHtml(e.severity)}</strong></td><td class="mono">${formatTimeShort(e.timestamp)}</td><td>${escapeHtml(e.title)}</td><td>${escapeHtml(e.detail)}</td></tr>
    `).join("");
    refreshEvidence();
  }

  // ---------- Simulator Helpers ----------
  function triggerFakeShutdown() {
    $("powerMenuOverlay").classList.add("hidden");
    $("fakeShutdownOverlay").classList.remove("hidden");
    $("fsAnim").classList.remove("hidden");
    $("fsDark").classList.add("hidden");
    sendCommand("POWER_MENU_INTERCEPT");
    setTimeout(() => {
      if (currentDevice()?.fakeShutdown) {
        $("fsAnim").classList.add("hidden");
        $("fsDark").classList.remove("hidden");
      }
    }, 1400);
  }

  function updatePinDots() {
    $("pinDots").querySelectorAll("span").forEach((s, i) => s.classList.toggle("filled", i < pinBuffer.length));
  }

  function submitPin() {
    if (pinBuffer === OWNER_PIN) {
      pinBuffer = ""; updatePinDots();
      sendCommand("UNLOCK_DEVICE");
      toastOnPhone("Owner Verified — Device Unlocked");
    } else {
      const bad = pinBuffer || "0000";
      pinBuffer = ""; updatePinDots(); shakePhone();
      toastOnPhone("Wrong PIN! Forensic photo captured.");
      sendCommand("FAILED_PIN_ATTEMPT", { pin: bad });
    }
  }

  // ---------- UI Bindings ----------
  function bindUI() {
    document.querySelectorAll(".tab").forEach((btn) => {
      btn.addEventListener("click", () => {
        document.querySelectorAll(".tab").forEach((b) => b.classList.remove("active"));
        document.querySelectorAll(".view").forEach((v) => v.classList.remove("active"));
        btn.classList.add("active");
        $(`view-${btn.dataset.tab}`).classList.add("active");
        window.scrollTo({ top: 0, behavior: "instant" });
        if (btn.dataset.tab === "evidence") refreshEvidence();
        if (btn.dataset.tab === "command" && lMap && mapMode === "street") {
          setTimeout(() => lMap.invalidateSize(), 100);
        }
      });
    });

    $("btnViewAllEvents").addEventListener("click", () => document.querySelector('.tab[data-tab="timeline"]').click());
    $("btnEvidenceQuick").addEventListener("click", () => document.querySelector('.tab[data-tab="evidence"]').click());
    $("btnMapStreet").addEventListener("click", () => setMapMode("street"));
    $("btnMapTactical").addEventListener("click", () => setMapMode("tactical"));

    $("audioToggleBtn").addEventListener("click", () => {
      audioEnabled = !audioEnabled;
      $("audioToggleBtn").textContent = audioEnabled ? "🔊 Sound On" : "🔇 Muted";
      if (audioEnabled) ensureAudio();
      syncSirenAudio(currentDevice()?.sirenActive);
    });

    $("btnSiren").addEventListener("click", () => {
      ensureAudio();
      sendCommand(currentDevice()?.sirenActive ? "SIREN_OFF" : "SIREN_ON");
    });
    $("btnFakeOff").addEventListener("click", () => {
      const dev = currentDevice();
      if (dev?.fakeShutdown) sendCommand("FAKE_SHUTDOWN_OFF");
      else {
        $("fsAnim").classList.remove("hidden"); $("fsDark").classList.add("hidden");
        sendCommand("FAKE_SHUTDOWN_ON");
        setTimeout(() => { if (currentDevice()?.fakeShutdown) { $("fsAnim").classList.add("hidden"); $("fsDark").classList.remove("hidden"); } }, 1200);
      }
    });
    $("btnSurvival").addEventListener("click", () => sendCommand(currentDevice()?.survivalMode ? "SURVIVAL_MODE_OFF" : "SURVIVAL_MODE_ON"));
    $("btnLock").addEventListener("click", () => sendCommand("LOCK_DEVICE"));

    const doCapture = () => {
      const dev = currentDevice();
      const imageData = dev ? generateForensicFrame("MANUAL_CAPTURE", dev) : null;
      sendCommand("CAPTURE_INTRUDER", { imageData });
    };
    $("btnCapture").addEventListener("click", doCapture);
    $("btnCaptureTab").addEventListener("click", doCapture);
    $("btnSimMove").addEventListener("click", () => sendCommand("TOGGLE_SIMULATION_MOVE"));

    // Geofence live controls
    $("gfEnabledToggle").addEventListener("change", (e) => sendCommand("UPDATE_GEOFENCE", { enabled: e.target.checked }));
    $("gfRadiusSlider").addEventListener("input", (e) => { $("gfRadiusVal").textContent = `${e.target.value}m`; });
    $("gfRadiusSlider").addEventListener("change", (e) => sendCommand("UPDATE_GEOFENCE", { radiusMeters: Number(e.target.value) }));

    // Lost mode controls
    $("btnSendLostMsg").addEventListener("click", () => {
      const msg = $("lostMsgInput").value.trim() || "This phone is locked & tracked. Reward for safe return.";
      const contact = $("lostContactInput").value.trim();
      sendCommand("SET_LOST_MESSAGE", { message: msg, contact });
    });
    $("btnClearLostMsg").addEventListener("click", () => {
      $("lostMsgInput").value = "";
      sendCommand("SET_LOST_MESSAGE", { message: "", contact: "" });
    });

    // SMS Fallback
    document.querySelectorAll(".sms-pill").forEach((b) => b.addEventListener("click", () => sendCommand("SMS_FALLBACK", { command: b.dataset.sms })));

    // Phone hardware & overlays
    const openPower = () => {
      const dev = currentDevice();
      if (dev?.fakeShutdown) { sendCommand("FAKE_SHUTDOWN_OFF"); toastOnPhone("Owner PIN required to power off"); return; }
      if (dev?.blockPowerMenu) $("powerMenuOverlay").classList.remove("hidden");
    };
    $("hwPowerBtn").addEventListener("click", openPower);
    $("ctlPower").addEventListener("click", openPower);
    $("pmCancelBtn").addEventListener("click", () => $("powerMenuOverlay").classList.add("hidden"));
    $("pmPowerOffBtn").addEventListener("click", triggerFakeShutdown);
    $("pmRestartBtn").addEventListener("click", () => {
      $("powerMenuOverlay").classList.add("hidden");
      toastOnPhone("Restart blocked — Owner PIN required!");
      sendCommand("QUICK_SETTINGS_BLOCKED", { control: "Hardware Restart" });
    });
    $("fsWakeBtn").addEventListener("click", () => { sendCommand("FAKE_SHUTDOWN_OFF"); toastOnPhone("Enter Owner PIN (1234)"); });

    const toggleQS = () => $("qsPanel").classList.toggle("hidden");
    $("qsToggleBtn").addEventListener("click", toggleQS);
    $("ctlQS").addEventListener("click", toggleQS);
    $("qsCloseBtn").addEventListener("click", () => $("qsPanel").classList.add("hidden"));
    document.querySelectorAll(".qs-tile").forEach((t) => t.addEventListener("click", () => {
      const ctl = t.dataset.control;
      shakePhone();
      toastOnPhone(`Blocked: ${ctl} locked by AegisLock`);
      sendCommand("QUICK_SETTINGS_BLOCKED", { control: ctl });
    }));

    $("pinKeypad").addEventListener("click", (e) => {
      const btn = e.target.closest("button"); if (!btn) return;
      const k = btn.dataset.key;
      if (k === "C") pinBuffer = "";
      else if (k === "OK") return submitPin();
      else if (pinBuffer.length < 4) {
        pinBuffer += k; updatePinDots();
        if (pinBuffer.length === 4) setTimeout(submitPin, 150);
        return;
      }
      updatePinDots();
    });

    $("sirenStopPhoneBtn").addEventListener("click", () => { sendCommand("UNLOCK_DEVICE"); toastOnPhone("Owner verified — Siren stopped"); });
    $("phoneLockAgainBtn").addEventListener("click", () => sendCommand("LOCK_DEVICE"));
    $("simTogglePower").addEventListener("change", (e) => sendCommand("UPDATE_SETTINGS", { blockPowerMenu: e.target.checked }));
    $("simToggleQS").addEventListener("change", (e) => sendCommand("UPDATE_SETTINGS", { blockQuickSettings: e.target.checked }));
    $("simToggleSilent").addEventListener("change", (e) => sendCommand("UPDATE_SETTINGS", { silentOverride: e.target.checked }));
    $("simToggleSurvival").addEventListener("change", (e) => sendCommand(e.target.checked ? "SURVIVAL_MODE_ON" : "SURVIVAL_MODE_OFF"));

    $("ctlSimSwap").addEventListener("click", () => sendCommand("SIMULATE_SIM_SWAP"));
    $("ctlLowBat").addEventListener("click", () => sendCommand("SIMULATE_LOW_BATTERY"));
    $("ctlReset").addEventListener("click", () => sendCommand("RESET_DEMO"));
    $("eventFilter").addEventListener("change", () => { const d = currentDevice(); if (d) renderEvents(d); });

    // Evidence & Pitch printing
    $("btnPrintEvidence").addEventListener("click", () => window.print());
    $("btnPrintPitch").addEventListener("click", () => window.print());
    $("btnCopyShareLink").addEventListener("click", async () => {
      const dev = currentDevice();
      try { await navigator.clipboard.writeText(`${location.origin}/?case=${dev?.shareToken || "DEMO"}`); } catch {}
      $("btnCopyShareLink").textContent = "Copied!";
      setTimeout(() => ($("btnCopyShareLink").textContent = "Copy Live Tracking Link"), 1800);
    });
    $("btnDownloadJson").addEventListener("click", async () => {
      const dev = currentDevice(); if (!dev) return;
      const data = await (await fetch(`/api/devices/${dev.id}/evidence`)).json();
      const a = document.createElement("a");
      a.href = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: "application/json" }));
      a.download = `aegislock-evidence-${dev.shareToken}.json`;
      a.click();
    });

    // Pair New Device Modal
    $("btnOpenPairModal").addEventListener("click", () => { $("pairResult").classList.add("hidden"); $("pairModal").classList.remove("hidden"); });
    $("btnClosePairModal").addEventListener("click", () => $("pairModal").classList.add("hidden"));
    $("btnConfirmPair").addEventListener("click", async () => {
      const res = await fetch("/api/devices", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          name: $("pairName").value.trim() || "New Protected Phone",
          model: $("pairModel").value.trim() || "Android 15",
          enrollmentTier: $("pairTier").value,
        }),
      });
      const data = await res.json();
      if (data.device) {
        devicesMap[data.device.id] = data.device;
        activeDeviceId = data.device.id;
        $("pairCodeValue").textContent = data.device.pairingCode;
        $("pairResult").classList.remove("hidden");
        renderAll();
      }
    });

    // Revenue Calculator
    const recalc = () => {
      const users = Number($("calcUsers").value);
      const conv = Number($("calcConv").value);
      const price = Number($("calcPrice").value);
      const b2b = Number($("calcB2b").value);
      const consMrr = Math.round(users * (conv / 100) * price);
      const b2bMrr = Math.round(b2b * 0.45);
      const arr = (consMrr + b2bMrr) * 12;
      $("calcUsersVal").textContent = users.toLocaleString();
      $("calcConvVal").textContent = `${conv}%`;
      $("calcPriceVal").textContent = `$${price.toFixed(2)}`;
      $("calcB2bVal").textContent = b2b.toLocaleString();
      $("outConsMrr").textContent = `$${consMrr.toLocaleString()}`;
      $("outB2bMrr").textContent = `$${b2bMrr.toLocaleString()}`;
      $("outArr").textContent = `$${arr.toLocaleString()}`;
      const fmtM = (n) => (n >= 1e6 ? `$${(n / 1e6).toFixed(2)}M` : `$${Math.round(n / 1000)}K`);
      $("outVal").textContent = `${fmtM(arr * 6)} – ${fmtM(arr * 9)}`;
    };
    ["calcUsers", "calcConv", "calcPrice", "calcB2b"].forEach((id) => $(id).addEventListener("input", recalc));
    recalc();

    // Phone Clock
    const tick = () => {
      const now = new Date();
      const hm = now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
      $("phoneClock").textContent = hm;
      $("lockBigTime").textContent = hm;
      $("lockDate").textContent = now.toLocaleDateString([], { weekday: "long", day: "numeric", month: "short" });
    };
    tick(); setInterval(tick, 15000);
  }

  bindUI();
  connectStream();
  requestAnimationFrame(animateLoop);
})();
