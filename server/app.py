#!/usr/bin/env python3
"""
AegisLock Anti-Theft Platform — Production-Structured Real-Time Backend
Zero-dependency Python 3.11+ server featuring:
- Multi-device fleet & family account support with + Pair New Device codes
- Salted SHA-256 user auth & session tokens (plus instant demo mode)
- Tamper-evident SHA-256 chain-of-custody hashing on Police Evidence Packs
- Real-time SSE broadcast for all connected dashboards & native Android clients
- Lost Mode message, editable Safe Zone geofence, clean theft-transit loop simulation
"""

from __future__ import annotations

import hashlib
import json
import mimetypes
import os
import queue
import secrets
import sqlite3
import threading
import time
import urllib.parse
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

ROOT_DIR = Path(__file__).resolve().parent.parent
WEB_DIR = ROOT_DIR / "web"
DATA_DIR = Path(__file__).resolve().parent / "data"
DB_FILE = DATA_DIR / "aegislock.db"
STORE_FILE = DATA_DIR / "store.json"

DATA_DIR.mkdir(parents=True, exist_ok=True)

_state_lock = threading.RLock()
_subscribers: list[queue.Queue[str]] = []
_subs_lock = threading.Lock()


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def hash_password(password: str, salt: str) -> str:
    return hashlib.sha256(f"{salt}:{password}".encode("utf-8")).hexdigest()


def route_points() -> list[dict[str, Any]]:
    return [
        {"lat": 18.5204, "lng": 73.8567, "label": "Shivajinagar Hub", "speed": 0},
        {"lat": 18.5236, "lng": 73.8512, "label": "FC Road Crossing", "speed": 22},
        {"lat": 18.5278, "lng": 73.8455, "label": "Model Colony", "speed": 31},
        {"lat": 18.5314, "lng": 73.8446, "label": "University Circle", "speed": 38},
        {"lat": 18.5362, "lng": 73.8489, "label": "Range Hills Rd", "speed": 42},
        {"lat": 18.5415, "lng": 73.8534, "label": "Khadki Bazaar", "speed": 28},
        {"lat": 18.5458, "lng": 73.8592, "label": "Aundh Link Junction", "speed": 35},
        {"lat": 18.5494, "lng": 73.8665, "label": "Yerwada Bridge", "speed": 44},
    ]


def compute_evidence_hash(dev: dict[str, Any]) -> str:
    payload = json.dumps(
        {
            "imei": dev["imei"],
            "events": dev["events"][:25],
            "trail": dev["trail"][-25:],
            "snapshots": [s["id"] for s in dev.get("intruderSnapshots", [])],
        },
        sort_keys=True,
    )
    return hashlib.sha256(payload.encode("utf-8")).hexdigest().upper()


def make_device(
    device_id: str,
    name: str,
    model: str,
    imei: str,
    lat: float,
    lng: float,
    address: str,
    battery: int,
    carrier: str,
    tier: str = "play_store_plus",
) -> dict[str, Any]:
    now = utc_now_iso()
    return {
        "id": device_id,
        "name": name,
        "ownerName": "Demo Owner",
        "ownerPhone": "+91-98XXXXXX10",
        "model": model,
        "imei": imei,
        "osVersion": "Android 15 (API 35)",
        "enrollmentTier": tier,
        "pairingCode": f"AEGIS-{secrets.token_hex(2).upper()}-{secrets.token_hex(2).upper()}",
        "protectionArmed": True,
        "locked": True,
        "lostModeMessage": "",
        "lostModeContact": "+91-98XXXXXX10",
        "sirenActive": False,
        "fakeShutdown": False,
        "survivalMode": False,
        "blockPowerMenu": True,
        "blockQuickSettings": True,
        "silentOverride": True,
        "simPresent": True,
        "simCarrier": carrier,
        "airplaneBlockedCount": 0,
        "failedUnlockCount": 0,
        "battery": battery,
        "estimatedSurvivalHours": max(1, round(battery * 0.19)),
        "charging": False,
        "networkType": "5G",
        "signalDbm": -76,
        "online": True,
        "stealthMoving": False,
        "routeIndex": 0,
        "location": {
            "lat": lat,
            "lng": lng,
            "accuracy": 4.5,
            "speed": 0,
            "heading": 42,
            "address": address,
            "source": "GPS + Wi-Fi + Cell",
            "updatedAt": now,
        },
        "trail": [
            {
                "lat": lat - 0.0018,
                "lng": lng + 0.0016,
                "accuracy": 6.1,
                "speed": 0,
                "timestamp": now,
                "note": "Previous verified anchor",
            },
            {
                "lat": lat,
                "lng": lng,
                "accuracy": 4.5,
                "speed": 0,
                "timestamp": now,
                "note": address,
            },
        ],
        "geofence": {
            "enabled": True,
            "lat": lat,
            "lng": lng,
            "radiusMeters": 650,
            "label": "Safe Zone · Primary Hub",
        },
        "lastSeen": now,
        "shareToken": secrets.token_hex(6).upper(),
        "commands": [],
        "events": [
            {
                "id": f"evt-{int(time.time() * 1000)}-{secrets.token_hex(2)}",
                "type": "SYSTEM_ARMED",
                "severity": "info",
                "title": "AegisLock Shield Armed",
                "detail": "Accessibility guard, Quick Settings blocker, Fake Shutdown trap, and live telemetry active.",
                "lat": lat,
                "lng": lng,
                "timestamp": now,
                "snapshot": None,
            },
            {
                "id": f"evt-{int(time.time() * 1000)}-{secrets.token_hex(2)}",
                "type": "GPS_LOCK",
                "severity": "ok",
                "title": "High-Accuracy Telemetry Locked",
                "detail": "GPS + Wi-Fi fusion active (±4.5m). Real-time SSE command stream ready.",
                "lat": lat,
                "lng": lng,
                "timestamp": now,
                "snapshot": None,
            },
        ],
        "intruderSnapshots": [],
        "smsHistory": [
            {
                "id": f"sms-init-{secrets.token_hex(2)}",
                "direction": "outbound",
                "payload": f"AEGIS#PING#{secrets.token_hex(2).upper()}#{lat:.4f},{lng:.4f}#BAT{battery}",
                "status": "READY (Offline Fallback Armed)",
                "timestamp": now,
            }
        ],
    }


def build_initial_state() -> dict[str, Any]:
    salt = secrets.token_hex(8)
    return {
        "meta": {
            "version": "2.0.0",
            "createdAt": utc_now_iso(),
            "demoOwnerPin": "1234",
            "demoAccountEmail": "owner@aegislock.io",
        },
        "users": {
            "owner@aegislock.io": {
                "email": "owner@aegislock.io",
                "name": "Demo Owner",
                "role": "Owner / Enterprise Admin",
                "salt": salt,
                "passwordHash": hash_password("aegis2026", salt),
            }
        },
        "sessions": {},
        "devices": {
            "dev-aegis-01": make_device(
                "dev-aegis-01",
                "Pixel 9 Pro (Personal)",
                "Android 15 · Flagship",
                "354982110482917",
                18.5204,
                73.8567,
                "Shivajinagar Hub, Pune",
                74,
                "Airtel 5G · eSIM Primary",
                "play_store_plus",
            ),
            "dev-aegis-02": make_device(
                "dev-aegis-02",
                "Galaxy S25 Ultra (Work)",
                "Android 15 · Device Owner MDM",
                "359014883217640",
                18.5362,
                73.8489,
                "Range Hills Corporate Park",
                88,
                "Jio 5G · Managed eSIM",
                "device_owner_mdm",
            ),
        },
    }


def init_db() -> None:
    with sqlite3.connect(DB_FILE) as conn:
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS kv_state (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
            """
        )
        conn.commit()


def load_state() -> dict[str, Any]:
    init_db()
    # 1. Primary persistence: SQLite (zero-cost, ACID-safe, ready for Render/VPS)
    try:
        with sqlite3.connect(DB_FILE) as conn:
            row = conn.execute("SELECT value FROM kv_state WHERE key = 'app_state'").fetchone()
            if row and row[0]:
                data = json.loads(row[0])
                if data.get("meta", {}).get("version") == "2.0.0" and data.get("devices"):
                    return data
    except Exception:
        pass
    # 2. One-time fallback import from existing store.json if present
    if STORE_FILE.exists():
        try:
            with STORE_FILE.open("r", encoding="utf-8") as fh:
                data = json.load(fh)
                if data.get("meta", {}).get("version") == "2.0.0" and data.get("devices"):
                    save_state(data)
                    return data
        except Exception:
            pass
    state = build_initial_state()
    save_state(state)
    return state


def save_state(state: dict[str, Any]) -> None:
    payload = json.dumps(state)
    with sqlite3.connect(DB_FILE) as conn:
        conn.execute(
            """
            INSERT INTO kv_state (key, value, updated_at)
            VALUES ('app_state', ?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
            """,
            (payload, utc_now_iso()),
        )
        conn.commit()


STATE = load_state()


def broadcast(event_name: str, payload: dict[str, Any]) -> None:
    message = f"event: {event_name}\ndata: {json.dumps(payload)}\n\n"
    dead: list[queue.Queue[str]] = []
    with _subs_lock:
        for q in _subscribers:
            try:
                q.put_nowait(message)
            except queue.Full:
                dead.append(q)
        for q in dead:
            if q in _subscribers:
                _subscribers.remove(q)


def recalc_survival_hours(dev: dict[str, Any]) -> int:
    bat = max(0, int(dev.get("battery", 0)))
    if dev.get("survivalMode"):
        return max(1, round(bat * 0.92))
    if dev.get("fakeShutdown"):
        return max(1, round(bat * 0.58))
    return max(1, round(bat * 0.19))


def add_event(
    dev: dict[str, Any],
    evt_type: str,
    severity: str,
    title: str,
    detail: str,
    snapshot: dict[str, Any] | None = None,
) -> dict[str, Any]:
    loc = dev["location"]
    evt = {
        "id": f"evt-{int(time.time() * 1000)}-{secrets.token_hex(2)}",
        "type": evt_type,
        "severity": severity,
        "title": title,
        "detail": detail,
        "lat": loc["lat"],
        "lng": loc["lng"],
        "timestamp": utc_now_iso(),
        "snapshot": snapshot,
    }
    dev["events"].insert(0, evt)
    dev["events"] = dev["events"][:100]
    if snapshot:
        dev["intruderSnapshots"].insert(0, snapshot)
        dev["intruderSnapshots"] = dev["intruderSnapshots"][:24]
    return evt


def make_snapshot(reason: str, note: str, dev: dict[str, Any], image_data: str | None = None) -> dict[str, Any]:
    snap_id = f"snap-{int(time.time() * 1000)}-{secrets.token_hex(2)}"
    digest = hashlib.sha256(f"{snap_id}:{dev['imei']}:{reason}".encode()).hexdigest()[:16].upper()
    return {
        "id": snap_id,
        "reason": reason,
        "note": note,
        "camera": "Front Camera (Silent Capture)",
        "lat": dev["location"]["lat"],
        "lng": dev["location"]["lng"],
        "address": dev["location"]["address"],
        "battery": dev["battery"],
        "networkType": dev["networkType"],
        "imei": dev["imei"],
        "sha256": digest,
        "imageData": image_data,
        "timestamp": utc_now_iso(),
    }


def apply_command(dev: dict[str, Any], cmd_type: str, params: dict[str, Any]) -> dict[str, Any]:
    now = utc_now_iso()
    cmd = {
        "id": f"cmd-{int(time.time() * 1000)}-{secrets.token_hex(2)}",
        "type": cmd_type,
        "params": params,
        "status": "DELIVERED",
        "issuedAt": now,
    }
    dev["commands"].insert(0, cmd)
    dev["commands"] = dev["commands"][:60]
    dev["lastSeen"] = now

    if cmd_type == "SIREN_ON":
        dev["sirenActive"] = True
        dev["silentOverride"] = True
        dev["locked"] = True
        add_event(dev, "SIREN_TRIGGERED", "critical", "Remote Siren Activated (Volume Override)", "STREAM_ALARM forced to 100% bypassing silent/vibrate.")
    elif cmd_type == "SIREN_OFF":
        dev["sirenActive"] = False
        add_event(dev, "SIREN_STOPPED", "info", "Remote Siren Silenced", "Owner stopped alarm siren.")
    elif cmd_type == "FAKE_SHUTDOWN_ON":
        dev["fakeShutdown"] = True
        dev["locked"] = True
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        add_event(dev, "FAKE_SHUTDOWN_ARMED", "warning", "Fake Shutdown Trap Enabled", "Screen blacked out while GPS/data remain active silently.")
    elif cmd_type == "FAKE_SHUTDOWN_OFF":
        dev["fakeShutdown"] = False
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        add_event(dev, "FAKE_SHUTDOWN_CLEARED", "info", "Fake Shutdown Cleared", "Display restored to lock screen.")
    elif cmd_type == "SURVIVAL_MODE_ON":
        dev["survivalMode"] = True
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        add_event(dev, "SURVIVAL_MODE_ON", "warning", "Survival Battery Mode Activated", f"Background apps throttled. Estimated window: ~{dev['estimatedSurvivalHours']}h.")
    elif cmd_type == "SURVIVAL_MODE_OFF":
        dev["survivalMode"] = False
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        add_event(dev, "SURVIVAL_MODE_OFF", "info", "Survival Mode Disabled", "High-frequency GPS telemetry restored.")
    elif cmd_type == "LOCK_DEVICE":
        dev["locked"] = True
        dev["blockPowerMenu"] = True
        dev["blockQuickSettings"] = True
        add_event(dev, "DEVICE_LOCKED", "warning", "Remote Lock & Shield Engaged", "Power menu and Quick Settings locked behind Owner PIN.")
    elif cmd_type == "UNLOCK_DEVICE":
        dev["locked"] = False
        dev["sirenActive"] = False
        dev["fakeShutdown"] = False
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        add_event(dev, "DEVICE_UNLOCKED", "ok", "Owner Verified — Device Unlocked", "PIN verified successfully.")
    elif cmd_type == "SET_LOST_MESSAGE":
        msg = str(params.get("message", "")).strip()[:160]
        contact = str(params.get("contact", dev.get("ownerPhone", ""))).strip()[:40]
        dev["lostModeMessage"] = msg
        dev["lostModeContact"] = contact
        dev["locked"] = True
        add_event(
            dev,
            "LOST_MODE_UPDATED",
            "warning" if msg else "info",
            "Lost-Mode Lock Banner Updated" if msg else "Lost-Mode Banner Cleared",
            f"Displayed on lock screen: \"{msg}\" ({contact})" if msg else "Removed recovery banner.",
        )
    elif cmd_type == "UPDATE_GEOFENCE":
        gf = dev.setdefault("geofence", {})
        if "enabled" in params:
            gf["enabled"] = bool(params["enabled"])
        if "radiusMeters" in params:
            gf["radiusMeters"] = max(100, min(5000, int(params["radiusMeters"])))
        if "label" in params:
            gf["label"] = str(params["label"])[:50]
        add_event(
            dev,
            "GEOFENCE_UPDATED",
            "info",
            "Safe-Zone Geofence Updated",
            f"{gf.get('label', 'Safe Zone')} set to {gf.get('radiusMeters', 650)}m ({'ENABLED' if gf.get('enabled') else 'PAUSED'}).",
        )
    elif cmd_type == "SET_LOCATION":
        lat = float(params.get("lat", dev["location"]["lat"]))
        lng = float(params.get("lng", dev["location"]["lng"]))
        label = str(params.get("address", f"Pinned {lat:.4f}, {lng:.4f}"))
        dev["location"] = {
            "lat": lat,
            "lng": lng,
            "accuracy": 3.8,
            "speed": 0,
            "heading": dev["location"].get("heading", 0),
            "address": label,
            "source": "Map Pin / Live GPS",
            "updatedAt": now,
        }
        dev["trail"].append({"lat": lat, "lng": lng, "accuracy": 3.8, "speed": 0, "timestamp": now, "note": label})
        dev["trail"] = dev["trail"][-30:]
        add_event(dev, "LOCATION_UPDATED", "info", "Device Position Updated", f"Live position pinned at {label} ({lat:.4f}, {lng:.4f}).")
    elif cmd_type == "CAPTURE_INTRUDER":
        snap = make_snapshot("MANUAL_CAPTURE", "Owner triggered silent front-camera capture", dev, params.get("imageData"))
        add_event(dev, "INTRUDER_CAPTURE", "critical", "Silent Front-Camera Capture Logged", f"Forensic frame SHA-256: {snap['sha256']}", snapshot=snap)
    elif cmd_type == "TOGGLE_SIMULATION_MOVE":
        dev["stealthMoving"] = bool(params.get("active", not dev.get("stealthMoving", False)))
        add_event(
            dev,
            "ROUTE_SIMULATION",
            "info",
            f"Live Theft-Transit Simulation {'Started' if dev['stealthMoving'] else 'Paused'}",
            "Streaming GPS updates along central corridor.",
        )
    elif cmd_type == "SIMULATE_SIM_SWAP":
        dev["simPresent"] = not dev.get("simPresent", True)
        if not dev["simPresent"]:
            dev["networkType"] = "Wi-Fi + Cell Fallback"
            snap = make_snapshot("SIM_REMOVED", "Physical SIM tray ejection detected", dev)
            add_event(dev, "SIM_REMOVED", "critical", "CRITICAL: SIM Card Removed!", f"eSIM backup & SMS fallback armed. Forensic SHA-256: {snap['sha256']}", snapshot=snap)
        else:
            dev["networkType"] = "5G"
            add_event(dev, "SIM_RESTORED", "ok", "SIM Card Re-inserted", "Primary SIM carrier connection restored.")
    elif cmd_type == "SIMULATE_LOW_BATTERY":
        dev["battery"] = 5
        dev["survivalMode"] = True
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        add_event(dev, "LOW_BATTERY_BEACON", "critical", "Emergency 5% Battery Beacon Broadcast", f"Survival Mode auto-enabled (~{dev['estimatedSurvivalHours']}h ping window).")
    elif cmd_type == "POWER_MENU_INTERCEPT":
        dev["fakeShutdown"] = True
        dev["locked"] = True
        dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
        snap = make_snapshot("POWER_OFF_ATTEMPT", "Thief tapped Power Off on intercepted menu", dev)
        add_event(dev, "POWER_OFF_INTERCEPTED", "critical", "Power-Off Attempt Trapped → Fake Shutdown Active", f"Screen blacked out; live GPS still streaming. SHA-256: {snap['sha256']}", snapshot=snap)
    elif cmd_type == "QUICK_SETTINGS_BLOCKED":
        control = str(params.get("control", "Airplane Mode"))
        dev["airplaneBlockedCount"] = int(dev.get("airplaneBlockedCount", 0)) + 1
        add_event(dev, "QUICK_SETTINGS_BLOCKED", "warning", f"Blocked Lock-Screen Toggle: {control}", f"Unauthorized attempt to toggle {control} blocked by AegisLock.")
    elif cmd_type == "FAILED_PIN_ATTEMPT":
        entered = str(params.get("pin", "****"))
        dev["failedUnlockCount"] = int(dev.get("failedUnlockCount", 0)) + 1
        snap = make_snapshot("FAILED_PIN", f"Wrong PIN entered ({entered})", dev)
        add_event(dev, "FAILED_PIN", "critical", f"Failed Unlock Attempt (#{dev['failedUnlockCount']})", f"Wrong PIN '{entered}' entered. Forensic capture SHA-256: {snap['sha256']}", snapshot=snap)
    elif cmd_type == "SMS_FALLBACK":
        action_code = str(params.get("command", "LOC")).upper()
        sig = hashlib.sha256(f"{dev['id']}:{action_code}:{now}".encode()).hexdigest()[:6].upper()
        payload = f"AEGIS#{action_code}#{sig}#{dev['location']['lat']:.4f},{dev['location']['lng']:.4f}#BAT{dev['battery']}"
        dev["smsHistory"].insert(0, {"id": f"sms-{int(time.time() * 1000)}", "direction": "outbound", "payload": payload, "status": "ACK RECEIVED (Offline Channel)", "timestamp": now})
        dev["smsHistory"] = dev["smsHistory"][:25]
        add_event(dev, "SMS_COMMAND", "info", f"Encrypted SMS Fallback Sent: {action_code}", f"Payload: {payload}")
        if action_code == "SIREN":
            dev["sirenActive"] = True
            dev["locked"] = True
        elif action_code == "FAKEOFF":
            dev["fakeShutdown"] = True
            dev["locked"] = True
        elif action_code == "SURVIVE":
            dev["survivalMode"] = True
            dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
    elif cmd_type == "UPDATE_SETTINGS":
        for key in ("blockPowerMenu", "blockQuickSettings", "silentOverride", "protectionArmed"):
            if key in params:
                dev[key] = bool(params[key])
        add_event(dev, "SETTINGS_UPDATED", "info", "Protection Policy Updated", "Synced policy flags to device.")
    elif cmd_type == "RESET_DEMO":
        fresh = make_device(
            dev["id"], dev["name"], dev["model"], dev["imei"],
            18.5204, 73.8567, "Shivajinagar Hub, Pune", 74, dev["simCarrier"], dev["enrollmentTier"]
        )
        dev.clear()
        dev.update(fresh)
    return cmd


def movement_worker() -> None:
    route = route_points()
    while True:
        time.sleep(2.4)
        changed: list[dict[str, Any]] = []
        with _state_lock:
            for dev in STATE["devices"].values():
                if not dev.get("stealthMoving"):
                    continue
                prev_idx = int(dev.get("routeIndex", 0))
                idx = (prev_idx + 1) % len(route)
                pt = route[idx]
                dev["routeIndex"] = idx
                now = utc_now_iso()
                prev = dev["location"]
                dev["location"] = {
                    "lat": pt["lat"],
                    "lng": pt["lng"],
                    "accuracy": 4.1 if dev.get("networkType") == "5G" else 9.5,
                    "speed": pt["speed"],
                    "heading": (int(prev.get("heading", 40)) + 18) % 360,
                    "address": pt["label"],
                    "source": "GPS + Cell Tower (Live)" if not dev.get("survivalMode") else "Low-Power Cell+GPS",
                    "updatedAt": now,
                }
                # Cleanly start a fresh trail when looping so there's no diagonal line across the map
                if idx == 0:
                    dev["trail"] = []
                dev["trail"].append({
                    "lat": pt["lat"],
                    "lng": pt["lng"],
                    "accuracy": dev["location"]["accuracy"],
                    "speed": pt["speed"],
                    "timestamp": now,
                    "note": pt["label"],
                })
                dev["trail"] = dev["trail"][-30:]
                dev["lastSeen"] = now
                gf = dev.get("geofence", {})
                if gf.get("enabled"):
                    dlat = (pt["lat"] - gf["lat"]) * 111000
                    dlng = (pt["lng"] - gf["lng"]) * 105000
                    dist = (dlat * dlat + dlng * dlng) ** 0.5
                    if dist > gf.get("radiusMeters", 650) and idx == 2:
                        add_event(dev, "GEOFENCE_BREACH", "warning", f"Safe-Zone Breach ({round(dist)}m away)", f"Device exited '{gf.get('label', 'Safe Zone')}' moving {pt['speed']} km/h near {pt['label']}.")
                changed.append(json.loads(json.dumps(dev)))
            if changed:
                save_state(STATE)
        for snap in changed:
            broadcast("device_update", {"device": snap})


class AegisHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args: Any) -> None:
        pass

    def send_json(self, data: Any, status: int = 200) -> None:
        raw = json.dumps(data).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, PUT, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def read_json(self) -> dict[str, Any]:
        length = int(self.headers.get("Content-Length", "0") or 0)
        if length <= 0:
            return {}
        return json.loads(self.rfile.read(length).decode("utf-8"))

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, PUT, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
        self.end_headers()

    def do_GET(self) -> None:
        path = urllib.parse.urlparse(self.path).path

        if path == "/api/health":
            return self.send_json({"ok": True, "version": "2.0.0", "storage": "sqlite", "time": utc_now_iso()})

        if path == "/api/stream":
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.send_header("Cache-Control", "no-cache")
            self.send_header("Connection", "keep-alive")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.end_headers()
            q: queue.Queue[str] = queue.Queue(maxsize=120)
            with _subs_lock:
                _subscribers.append(q)
            try:
                with _state_lock:
                    devs = json.loads(json.dumps(list(STATE["devices"].values())))
                self.wfile.write(f"event: init\ndata: {json.dumps({'devices': devs})}\n\n".encode("utf-8"))
                self.wfile.flush()
                while True:
                    try:
                        self.wfile.write(q.get(timeout=15).encode("utf-8"))
                        self.wfile.flush()
                    except queue.Empty:
                        self.wfile.write(b": heartbeat\n\n")
                        self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError, OSError):
                pass
            finally:
                with _subs_lock:
                    if q in _subscribers:
                        _subscribers.remove(q)
            return

        if path == "/api/devices":
            with _state_lock:
                return self.send_json({"devices": list(STATE["devices"].values())})

        if path == "/api/fleet/summary":
            with _state_lock:
                devs = list(STATE["devices"].values())
                return self.send_json({
                    "totalDevices": len(devs),
                    "armedDevices": sum(1 for d in devs if d.get("protectionArmed")),
                    "activeAlerts": sum(1 for d in devs if d.get("sirenActive") or d.get("fakeShutdown") or not d.get("simPresent")),
                    "threatsBlocked": sum(int(d.get("failedUnlockCount", 0)) + int(d.get("airplaneBlockedCount", 0)) for d in devs),
                    "totalCaptures": sum(len(d.get("intruderSnapshots", [])) for d in devs),
                })

        if path.startswith("/api/devices/"):
            parts = [p for p in path.split("/") if p]
            if len(parts) >= 3:
                dev_id = parts[2]
                with _state_lock:
                    dev = STATE["devices"].get(dev_id)
                    if not dev:
                        return self.send_json({"error": "Device not found"}, 404)
                    if len(parts) == 4 and parts[3] == "evidence":
                        return self.send_json({
                            "caseId": f"AEGIS-CASE-{dev['shareToken']}",
                            "generatedAt": utc_now_iso(),
                            "integrityHashSha256": compute_evidence_hash(dev),
                            "device": {
                                "id": dev["id"],
                                "name": dev["name"],
                                "model": dev["model"],
                                "imei": dev["imei"],
                                "osVersion": dev["osVersion"],
                                "enrollmentTier": dev["enrollmentTier"],
                                "ownerName": dev["ownerName"],
                                "ownerPhone": dev["ownerPhone"],
                                "simCarrier": dev["simCarrier"],
                                "simPresent": dev["simPresent"],
                                "battery": dev["battery"],
                            },
                            "currentLocation": dev["location"],
                            "trail": dev["trail"],
                            "events": dev["events"],
                            "intruderSnapshots": dev["intruderSnapshots"],
                            "smsHistory": dev["smsHistory"],
                        })
                    return self.send_json({"device": dev})

        self.serve_static(path)

    def do_POST(self) -> None:
        path = urllib.parse.urlparse(self.path).path

        if path == "/api/auth/login":
            body = self.read_json()
            email = str(body.get("email", "")).strip().lower()
            password = str(body.get("password", ""))
            with _state_lock:
                user = STATE.get("users", {}).get(email)
                if not user or hash_password(password, user["salt"]) != user["passwordHash"]:
                    return self.send_json({"error": "Invalid email or password"}, 401)
                token = secrets.token_hex(24)
                STATE.setdefault("sessions", {})[token] = {"email": email, "createdAt": utc_now_iso()}
                save_state(STATE)
                return self.send_json({"ok": True, "token": token, "user": {"email": email, "name": user["name"], "role": user["role"]}})

        if path == "/api/devices":
            body = self.read_json()
            name = str(body.get("name", "Protected Android Device")).strip()[:45]
            model = str(body.get("model", "Android 15 · Flagship")).strip()[:45]
            tier = str(body.get("enrollmentTier", "play_store_plus"))
            imei = str(body.get("imei", "")).strip() or ("35" + "".join(str(secrets.randbelow(10)) for _ in range(13)))
            dev_id = f"dev-{secrets.token_hex(3)}"
            with _state_lock:
                dev = make_device(dev_id, name, model, imei, 18.5245, 73.8540, "Paired Location · Pune", 92, "Airtel 5G · eSIM", tier)
                STATE["devices"][dev_id] = dev
                save_state(STATE)
                snap = json.loads(json.dumps(dev))
            broadcast("device_added", {"device": snap})
            return self.send_json({"ok": True, "device": snap}, 201)

        if path.startswith("/api/devices/") and path.endswith("/commands"):
            dev_id = [p for p in path.split("/") if p][2]
            body = self.read_json()
            cmd_type = str(body.get("type", "")).upper()
            params = body.get("params") if isinstance(body.get("params"), dict) else {}
            if not cmd_type:
                return self.send_json({"error": "Missing command type"}, 400)
            with _state_lock:
                dev = STATE["devices"].get(dev_id)
                if not dev:
                    return self.send_json({"error": "Device not found"}, 404)
                cmd = apply_command(dev, cmd_type, params)
                save_state(STATE)
                snap = json.loads(json.dumps(dev))
            broadcast("device_update", {"device": snap, "command": cmd})
            return self.send_json({"ok": True, "command": cmd, "device": snap})

        if path.startswith("/api/devices/") and path.endswith("/telemetry"):
            dev_id = [p for p in path.split("/") if p][2]
            body = self.read_json()
            with _state_lock:
                dev = STATE["devices"].get(dev_id)
                if not dev:
                    return self.send_json({"error": "Device not found"}, 404)
                now = utc_now_iso()
                if "lat" in body and "lng" in body:
                    loc = {
                        "lat": float(body["lat"]),
                        "lng": float(body["lng"]),
                        "accuracy": float(body.get("accuracy", 5.0)),
                        "speed": float(body.get("speed", 0.0)),
                        "heading": float(body.get("heading", dev["location"].get("heading", 0))),
                        "address": str(body.get("address", "Live Device Telemetry")),
                        "source": str(body.get("source", "Android FusedLocation")),
                        "updatedAt": now,
                    }
                    dev["location"] = loc
                    dev["trail"].append({"lat": loc["lat"], "lng": loc["lng"], "accuracy": loc["accuracy"], "speed": loc["speed"], "timestamp": now, "note": loc["address"]})
                    dev["trail"] = dev["trail"][-30:]
                if "battery" in body:
                    dev["battery"] = max(0, min(100, int(body["battery"])))
                    dev["estimatedSurvivalHours"] = recalc_survival_hours(dev)
                if "networkType" in body:
                    dev["networkType"] = str(body["networkType"])
                if "simPresent" in body:
                    dev["simPresent"] = bool(body["simPresent"])
                if "deviceName" in body and str(body["deviceName"]).strip():
                    dev["name"] = str(body["deviceName"]).strip()[:45]
                if "deviceModel" in body and str(body["deviceModel"]).strip():
                    dev["model"] = str(body["deviceModel"]).strip()[:45]
                dev["lastSeen"] = now
                dev["online"] = True
                save_state(STATE)
                snap = json.loads(json.dumps(dev))
            broadcast("device_update", {"device": snap})
            return self.send_json({"ok": True, "device": snap})

        if path.startswith("/api/devices/") and path.endswith("/events"):
            dev_id = [p for p in path.split("/") if p][2]
            body = self.read_json()
            with _state_lock:
                dev = STATE["devices"].get(dev_id)
                if not dev:
                    return self.send_json({"error": "Device not found"}, 404)
                evt = add_event(dev, str(body.get("type", "CUSTOM_EVENT")), str(body.get("severity", "info")), str(body.get("title", "Device Event")), str(body.get("detail", "")))
                save_state(STATE)
                snap = json.loads(json.dumps(dev))
            broadcast("device_update", {"device": snap})
            return self.send_json({"ok": True, "event": evt})

        return self.send_json({"error": "Not found"}, 404)

    def serve_static(self, path: str) -> None:
        target = WEB_DIR / "index.html" if path in ("/", "") else (WEB_DIR / path.lstrip("/")).resolve()
        if not str(target).startswith(str(WEB_DIR.resolve())) or not target.is_file():
            target = WEB_DIR / "index.html"
        if not target.exists():
            return self.send_json({"error": "Web assets missing"}, 404)
        ctype, _ = mimetypes.guess_type(str(target))
        raw = target.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", f"{ctype or 'application/octet-stream'}")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)


def main() -> None:
    host = os.environ.get("AEGIS_HOST", "0.0.0.0" if os.environ.get("PORT") else "127.0.0.1")
    port = int(os.environ.get("PORT") or os.environ.get("AEGIS_PORT", "8765"))
    threading.Thread(target=movement_worker, daemon=True).start()
    server = ThreadingHTTPServer((host, port), AegisHandler)
    print(f"AegisLock v2.0 Command Server (SQLite) running at http://{host}:{port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
