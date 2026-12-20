# DialDuo Privacy Policy

**Effective / Last updated: December 2026**

DialDuo is a local-first SIP and SIM phone dialer for Android developed by Nazim U. Naeem. DialDuo is engineered to keep your communications, credentials, contacts, and call history strictly under your control on your device—with **no developer-operated backend servers, no mandatory sign-in, no third-party advertising SDKs, no behavioral analytics, and no sale or sharing of personal data**.

---

## 1. Zero Developer Collection & No Tracking

DialDuo does **not** operate any developer-hosted servers to collect, receive, store, analyze, or monetize your personal information:

- **No Developer Accounts:** You can use DialDuo without creating a developer account or submitting an email address to us.
- **No Analytics, Telemetry, Push Relays, or Ads:** DialDuo includes zero analytics trackers, zero crash-reporting uploaders, zero advertising IDs (`AD_ID`), zero ad networks, zero Google Play Services SDKs, and zero Firebase/FCM push notification tokens or relays.
- **No Address Book Harvesting:** DialDuo never uploads, scrapes, or shares your device contacts list with us or any third party.

---

## 2. Data Stored Locally on Your Device & Security Protections

All personal application data is stored on your device in app-private storage (`DataStore` and local `Room` databases) protected by Android OS app sandboxing:

- **SIP, STUN & TURN Credentials (Encrypted at Rest):** Account servers, usernames, digest auth IDs, and passwords you configure are stored locally. Sensitive passwords (SIP account passwords and TURN relay credentials) are encrypted at rest using **AES-256-GCM** keys managed by the **Android Keystore** hardware/OS security module.
- **Exclusion from Cloud Backup & Device Transfer:** Android Auto Backup (`backup_rules.xml`) and device-to-device transfer rules (`data_extraction_rules.xml`) explicitly **exclude** your credential store and call recordings so sensitive secrets and audio never sync automatically to cloud backup providers.
- **Call History, Statistics & Scheduled Calls:** Unified SIP and system call logs (including locally detected forwarded-call flags for SIM calls), call duration/activity statistics, and scheduled call reminders are processed and stored strictly on your device.
- **Call Recordings & Audible Recording Consent Voice:** When you enable Auto-Record or manually tap Record during a SIP call, recordings are stored exclusively in app-private storage (`IPDialRecordings`) without requiring broad storage permissions. Filenames may include the configured line label, dialed/caller number, and timestamp for your local organization. When **Recording Start Voice** is enabled, DialDuo synthesizes *"This call is now being recorded"* locally on your device via Android Text-to-Speech (or uses a bundled audio cue fallback) and plays it into the call audio so all active participants are informed. You are solely responsible for complying with applicable call-recording consent laws in your jurisdiction.
- **Local Folder Backups & Restores (User-Initiated):** When you run a manual backup or configure scheduled local backups via Backup & Restore, DialDuo writes only the categories you select (settings, SIP accounts, call history, and/or recordings) to the local device folder you explicitly choose through Android's Storage Access Framework. Backups are never transmitted to developer servers. Because files written to a user-chosen shared folder live outside DialDuo's private sandbox, please protect that destination folder appropriately.
- **Preferences, Home Screen Widgets & Local Diagnostics:** Visual themes, dialpad and incoming call styles, codec selections, TrueName local cache, and in-memory diagnostic SIP activity logs (kept locally on your device and never uploaded unless you explicitly copy or share them) remain on-device. Home screen widgets read only cached data stored locally on your device.

---

## 3. Android Permissions & Minimal Privilege Guarantee

DialDuo requests Android permissions strictly when required for calling, telecom integration, and user-initiated features:

- **Microphone & Audio (`RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`):** Captures your voice during VoIP calls, records calls when enabled or triggered, and manages earpiece/speaker/Bluetooth audio routing.
- **Contacts (`READ_CONTACTS`):** Displays your phonebook inside DialDuo, matches caller names and photos locally, and enables speed dial/favorites widgets. Editing or adding contacts hands off to your device's system Contacts app.
- **Phone State, Telecom & Call Log (`READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `MANAGE_OWN_CALLS`, `READ_CALL_LOG`, `WRITE_CALL_LOG`):** Manages SIM and SIP calls via Android Telecom, switches SIM lines, detects carrier-forwarded SIM calls locally, updates unified call history, and allows DialDuo to function as your Default Phone App if you choose.
- **Notifications, Alerts & Keep-Alive (`POST_NOTIFICATIONS`, `USE_FULL_SCREEN_INTENT`, `WAKE_LOCK`, `VIBRATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM`):** Displays incoming and ongoing call controls and per-line SIP registration status, keeps direct SIP registration reliable across background states and reboots, and triggers scheduled call reminders you create.
- **App Updates (`INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`):** Connects to your configured servers/optional services, detects network changes for SIP reconnection, and installs signed APK updates from GitHub Releases only when you approve installation.

**Permissions We Explicitly Do NOT Request:**
DialDuo does **not** request Device Location (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`), Camera (`CAMERA`), SMS sending/reading (`SEND_SMS` / `READ_SMS`), or broad Storage/Media permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`).

---

## 4. Network Connections & Opt-In Third-Party Services

DialDuo initiates network connections **only** for core calling or optional integrations you explicitly configure or sign into:

- **Your Configured SIP, STUN & TURN Providers:** SIP registration, incoming call signaling, voice media (RTP, or TLS/SRTP when configured), optional HTTPS SIP balance URLs, and (for supported AmarIP/BanglaCall and Webvoice/iCallBD accounts, toggleable in **Settings → Calls**) direct CDR missed-call checks after reconnecting communicate strictly between your device and the providers you enter—without passing through Google, Firebase, or third-party push relays—subject to your providers' privacy policies and security practices. Any temporary session token used for CDR checks is encrypted at rest via Android Keystore.
- **Opt-In Caller ID Lookup (TrueName / Truecaller API):** Only if you voluntarily sign in with your phone number and OTP inside **Settings → Caller ID (TrueName)** does DialDuo transmit your verification phone number, OTP, session token, and unknown incoming/call-history phone numbers directly over HTTPS to Truecaller APIs (`*.truecaller.com`) to resolve caller names and spam scores. DialDuo **never** uploads your saved contacts list, caches lookup results locally on your device, and lets you clear the cache or sign out at any time.
- **Opt-In Mobile Operator Balance Portals:** Only if you explicitly sign in to link a Banglalink (MyBL), Grameenphone (MyGP), Airtel/Cirkle, Robi, or Teletalk number in the **Balance** screen does DialDuo send your phone number, OTP/login credentials, and session cookies/tokens directly over HTTPS to that carrier's official endpoints (`banglalink.net`, `grameenphone.com`, `cirkle.digital`, `robi.com.bd`, `teletalk.com.bd`) strictly to retrieve and display your balance, minutes, and data status on your device. Session tokens are stored locally and can be cleared anytime by unlinking or logging out.
- **GitHub Releases (`api.github.com` / `github.com`):** Used solely to check for newer public DialDuo releases and download signed APK installers over HTTPS when you choose to update.
- **External App, SMS Quick-Reply & Link Handoffs:** DialDuo checks locally on your device whether compatible third-party calling apps (such as WhatsApp, Telegram, Google Meet, Signal, Viber, or Messenger) are installed only to display quick-action buttons in Contact Details; this local check is never transmitted off your device. Tapping **Message** or a quick-reply preset (including in the **Center Swipe** incoming call style) never sends an SMS automatically—it opens your default messaging app with the draft pre-filled via `smsto:` so you review and send it yourself. External apps or websites (`t.me/IPDial`, `supportkori.com`) open only upon your direct tap.

---

## 5. Data Retention, Deletion & User Control

You retain complete ownership and control over your data at all times:

- **Granular In-App Deletion:** You can remove individual SIP accounts, log out of TrueName or clear its local cache, unlink/sign out of any SIM balance line, delete individual call recordings, clear call history, or reset all app preferences directly inside DialDuo.
- **Permission Revocation:** You can revoke any runtime permission anytime in Android **Settings → Apps → DialDuo → Permissions**.
- **Complete Removal:** Uninstalling DialDuo permanently erases all app-private data, cached tokens, Keystore-encrypted credentials, and private recordings stored inside the app sandbox (excluding any files you manually exported to shared external folders).

---

## 6. Children's Privacy

DialDuo is a general-audience communications utility and is not directed to children under 13 (or the applicable age of digital consent in your jurisdiction). Because we do not collect personal data on developer servers, we do not knowingly collect personal information from children.

---

## 7. Changes & Contact

We may update this Privacy Policy when new features or permissions are introduced; the **Last updated** date above reflects the latest revision. For privacy questions, security disclosures, or source inspection, visit:

- **GitHub Repository:** https://github.com/nazimunaeem/IPDial
- **Community Support:** https://t.me/IPDial
