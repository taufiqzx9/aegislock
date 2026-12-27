# AegisLock — \$0 / ₹0 Free Launch Guide

You can deploy the live HTTPS backend, compile the real Android APK, and test with your first 20–50 users **without spending any money**.

---

## Step 1: Upload This Folder to a Free GitHub Repo
1. Create a free account at **github.com**.
2. Create a new repository named `aegislock` (Private or Public).
3. Upload the contents of `C:\Users\dpopu\.gemini\antigravity\scratch\aegislock\` to that repo (including the `.github/` folder, `Dockerfile`, `render.yaml`, `server/`, `web/`, and `android-app/`).

*(The `.gitignore` already protects local databases, build artifacts, and signing keys.)*

---

## Step 2: Deploy Your Live HTTPS Backend for \$0 (Render)
1. Sign up free at **render.com** using your GitHub account.
2. Click **New → Blueprint** (or **New → Web Service**) and select your `aegislock` repository.
3. Render automatically reads `render.yaml` + `Dockerfile` and deploys on the **Free** plan.
4. Wait ~2 minutes. You will get a live free HTTPS URL such as:
   ```
   https://aegislock-command-center.onrender.com
   ```
5. Verify health by opening `https://<your-app>.onrender.com/api/health` — it should return `{"ok": true, "storage": "sqlite", ...}`.

> **Tip:** Render's free tier sleeps after inactivity and wakes in ~30s on the next request. Free SQLite resets when the container redeploys, so when you get your first paying users, plug in a **free Supabase PostgreSQL** database.

---

## Step 3: Build Your Real Android APK for \$0 (No Powerful PC Needed!)
1. Inside your GitHub repository, click the **Actions** tab.
2. Select **Build Free Android APK** → click **Run workflow**.
3. Paste your live Render API URL:
   ```
   https://<your-app>.onrender.com/api
   ```
4. Click **Run workflow**. In ~3 minutes, GitHub builds the real APK on their cloud servers for free!
5. Scroll to **Artifacts** and download **`AegisLock-debug-apk`** (`app-debug.apk`).

*(You can also open `android-app/` locally in Android Studio anytime — Android Studio is completely free.)*

---

## Step 4: Test on a Real Phone & Get Your First Paying Users
1. Send `app-debug.apk` to your own Android phone (install via *Allow unknown apps* — zero Play Store fee needed yet).
2. Open **AegisLock** → enter your free Render API URL, pairing code (from the web dashboard's **`+ Pair New Device`** button), set your Owner PIN, check the Owner Consent box, and tap **Pair & Arm AegisLock**.
3. Open your live dashboard on any laptop/phone browser and test live tracking, siren override, Fake Shutdown, and Lost Mode!
4. Show this live working demo to:
   - Family & college groups
   - 2–5 local mobile phone shops or repair shops (offer commission per protected phone)
   - Offer a **Founding Plan** (e.g., **₹99–₹199/year** or **\$2/year**).
5. Use your **first \$25 earned** to pay the one-time Google Play Developer fee and publish publicly!
