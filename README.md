# AegisLock — Anti-Theft Platform (Full Stack + Native Android)

AegisLock is a production-structured anti-theft platform built for both **consumer protection** and **OEM / B2B / insurer licensing**.

## What's Inside

1. **`server/app.py`** — Zero-dependency real-time Python 3.11+ REST API & Server-Sent Events (SSE) backend with persistent JSON state (`server/data/store.json`).
2. **`web/`** — Live **Owner Command Center + Interactive Android Phone Simulator** (side-by-side live demo):
   - Live tactical GPS map with pulsing beacon, breadcrumb trail, Safe Zone geofence, and theft-transit route simulator
   - Remote Siren (with real Web Audio alarm overriding silent mode)
   - Fake Shutdown Trap (black screen to thief while GPS streams silently)
   - Survival Battery Mode estimator
   - Interactive Phone Simulator (Power button intercept, Quick Settings blockers, wrong-PIN intruder capture, SIM swap & low battery alerts)
   - Police Evidence Pack (printable/PDF-ready dossier + JSON export + shareable link)
   - OEM & Monetization Hub (Play Store vs. Device Owner vs. Firmware SDK capability matrix + interactive revenue/acquisition valuation calculator)
3. **`android-app/`** — Complete native **Android Kotlin + Jetpack Compose (Material 3)** project wired to the exact same API endpoints:
   - `LocationTrackingService.kt` (FusedLocation + Survival Mode polling)
   - `FakeShutdownOverlayService.kt` (stealth black overlay)
   - `PowerMenuAccessibilityService.kt` (lock-screen power menu & Quick Settings guard)
   - `SirenManager.kt` (`STREAM_ALARM` volume override)
   - `PinVault.kt` (salted SHA-256 PIN storage)
   - `SecurityReceivers.kt` (Device Admin failed-PIN watch, SMS fallback commands, SIM removal alert)

## Run Live Right Now

Double-click **`start.bat`**, or run in PowerShell:

```powershell
& "C:\Users\dpopu\.gemini\antigravity\scratch\py\python.exe" "C:\Users\dpopu\.gemini\antigravity\scratch\aegislock\server\app.py"
```

Then open **http://127.0.0.1:8765** in your browser.  
Owner Demo PIN inside the phone simulator: **`1234`**.

## Realistic Path to OEM Acquisition

- **Tier 1 (Play Store Consumer):** Live tracking, remote siren, theft alerts, intruder capture, police evidence pack, subscriptions (\$2–\$5/mo).
- **Tier 2 (Device Owner / MDM / B2B):** EMI/phone-financing protection, insurers, enterprise fleets (blocks factory reset via Recovery Mode policy).
- **Tier 3 (OEM Firmware SDK):** Pre-installed with bootloader power-button auth, eSIM persistence, and BLE powered-off finding — licensed to smartphone makers.
