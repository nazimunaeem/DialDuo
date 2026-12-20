<div align="center">

# 📞 DialDuo

**A clean, modern, privacy-first SIP & SIM softphone for Android.**

[![Latest release](https://img.shields.io/github/v/release/nazimunaeem/IPDial?style=flat-square&logo=github&label=latest)](https://github.com/nazimunaeem/IPDial/releases/latest)
[![Total downloads](https://img.shields.io/github/downloads/nazimunaeem/IPDial/total?style=flat-square&logo=github&label=downloads)](https://github.com/nazimunaeem/IPDial/releases)
[![Stars](https://img.shields.io/github/stars/nazimunaeem/IPDial?style=flat-square&logo=github&label=stars)](https://github.com/nazimunaeem/IPDial/stargazers)
[![Forks](https://img.shields.io/github/forks/nazimunaeem/IPDial?style=flat-square&logo=github&label=forks)](https://github.com/nazimunaeem/IPDial/forks)
[![Issues](https://img.shields.io/github/issues/nazimunaeem/IPDial?style=flat-square&logo=github&label=issues)](https://github.com/nazimunaeem/IPDial/issues)
[![Last commit](https://img.shields.io/github/last-commit/nazimunaeem/IPDial?style=flat-square&logo=github)](https://github.com/nazimunaeem/IPDial/commits/main)
[![License](https://img.shields.io/github/license/nazimunaeem/IPDial?style=flat-square&label=license)](LICENSE)

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)
![PJSIP](https://img.shields.io/badge/PJSIP-2.5-1E6B3C?style=flat-square)
![Min SDK](https://img.shields.io/badge/minSdk-26-3DDC84?style=flat-square)

[**⬇️ Download the latest APK**](https://github.com/nazimunaeem/IPDial/releases/latest) · [Privacy Policy](privacy_policy.md) · [Report a bug](https://github.com/nazimunaeem/IPDial/issues/new) · [Support the developer](https://www.supportkori.com/nazimunaeem)

</div>

---

**DialDuo** *(repository: IPDial)* is an open-source, local-first SIP VoIP and SIM phone dialer for Android. Built with Kotlin, Jetpack Compose, and PJSIP, it runs directly against your own SIP providers with **no developer backend, no Google Play Services, no Firebase/FCM push relays, no ads, and no telemetry**.

## 📥 Download

<a href="https://github.com/nazimunaeem/IPDial/releases/latest">
  <img src="https://img.shields.io/badge/Download_Latest_APK-1E6B3C?style=for-the-badge&logo=android&logoColor=white" alt="Download latest APK">
</a>

- **Latest version:** [![Latest release](https://img.shields.io/github/v/release/nazimunaeem/IPDial?style=flat-square&label=)](https://github.com/nazimunaeem/IPDial/releases/latest) · **Latest downloads:** [![Latest downloads](https://img.shields.io/github/downloads/nazimunaeem/IPDial/latest/total?style=flat-square&label=)](https://github.com/nazimunaeem/IPDial/releases/latest)
- **All versions:** [GitHub Releases](https://github.com/nazimunaeem/IPDial/releases)
- **Total downloads:** [![Total downloads](https://img.shields.io/github/downloads/nazimunaeem/IPDial/total?style=flat-square&label=)](https://github.com/nazimunaeem/IPDial/releases)
- **Requirements:** Android 8.0+ (API 26) on a 64-bit ARM (`arm64-v8a`) device

> Every release APK is built, signed, and verified automatically via GitHub Actions. Enable **Install unknown apps** for your browser (or for DialDuo when using the built-in updater) when prompted.

## 🚀 Key Features

- **Unified SIP & SIM Calling (Default Phone App):** Make and receive multi-account SIP/VoIP calls alongside dual-SIM cellular calls with Telecom integration, hold, swap, conference/merge, DTMF keypad, forwarded SIM call flagging, proximity wake lock, and hardware volume-button ringtone silence.
- **6 Incoming Call Styles & Liquid Glass Themes:** Choose from **Slider**, **Buttons**, **Pebble Tap**, **Pebble Swipe**, **Swipe Buttons** (any-direction swipe), and **Center Swipe** (swipe up to answer, tap to drop or open quick-reply SMS options), paired with **Auto Glass**, **Quartz** (light), and **Obsidian** (dark) glass modes, custom dialpad styles, and adaptive launcher icons.
- **Resilient Direct SIP Connectivity:** Built-in Echo Cancellation, Noise Suppression, configurable audio codecs (G.722, PCMU/PCMA, G.729, GSM), ICE + STUN/TURN (UDP/TCP/TLS), IPv6/NAT64 media-address alignment, automatic Wi-Fi ↔ Mobile Data handover recovery, live per-line registration status indicators in the SIP notification, and direct keep-alive without any FCM/Google push dependencies.
- **Call Recording with Consent Voice:** Record SIP calls manually or automatically into app-private storage with zero broad storage permissions, plus an optional on-device *"This call is now being recorded"* voice announcement.
- **Unified Balance Tab & Header Pill:** Monitor SIP account balances alongside opt-in carrier portals (Grameenphone, Banglalink, Airtel/Cirkle, Robi, Teletalk) in a reorderable grid and status header.
- **Smart Contacts, History & Call Statistics:** Grouped call history with all-time filters and forwarded-call indicators, universal and per-contact call analytics charts, Contact Details with third-party app and SMS handoffs, and opt-in TrueName caller/spam lookup.
- **Call Scheduler & Home Screen Widgets:** Schedule call reminders with exact alarms and pin Balances, Favorite Contacts, Quick Call Contact, and Quick Dial & Schedule widgets.
- **Encrypted Storage & Local Folder Backups:** SIP and TURN passwords are encrypted at rest with AES-256-GCM via Android Keystore and excluded from cloud backups; export or schedule backups to any local folder via Android's Storage Access Framework.
- **Signed In-App Updates:** Check GitHub Releases and install verified APK updates directly from the app.

## 🧱 Tech Stack

| Area | Technology |
| --- | --- |
| Language | Kotlin |
| UI | Jetpack Compose + Material 3 |
| SIP / Media | PJSIP 2.5 (`pjsua2`) |
| Persistence | Room + DataStore + Android Keystore (AES-256-GCM) |
| Networking & Phone Parsing | OkHttp + offline `libphonenumber` (opt-in lookups & formatting) |
| Calls on Android | Telecom `ConnectionService` (SIP) + `InCallService` (SIM) |
| Background & Scheduling | Foreground `SipService`, `WorkManager`, `AlarmManager` |
| Push / Cloud Dependencies | None (direct SIP registration; zero Firebase/FCM or Google Play Services) |
| CI / Releases | GitHub Actions (unit tests + signed universal APK) |

## 🔒 Privacy & Security

DialDuo is local-first by design: no developer servers, no analytics, no ad SDKs, no Firebase/FCM push relays, and no Google Play Services. Read the full [Privacy Policy](privacy_policy.md).

## 🤝 Open Source & Support

DialDuo is an open-source project. If you find it useful, please **star the repository** — it helps others discover the project.

- ⭐ [Star this repo](https://github.com/nazimunaeem/IPDial/stargazers)
- 🐛 [Report a bug or request a feature](https://github.com/nazimunaeem/IPDial/issues)
- 🔀 [Fork and contribute](https://github.com/nazimunaeem/IPDial/fork)

<a href="https://www.supportkori.com/nazimunaeem"><img src="https://img.shields.io/badge/Support%20Kori-Support%20the%20Developer-1E6B3C?style=for-the-badge" alt="Support Kori"></a>

<a href="https://star-history.com/#nazimunaeem/IPDial&Date">
  <img src="https://api.star-history.com/svg?repos=nazimunaeem/IPDial&type=Date" alt="Star history" width="600">
</a>

---

## 👨‍💻 Developer Information

**NAZIM U. NAEEM**

[![Facebook](https://img.shields.io/badge/Facebook-1877F2?style=for-the-badge&logo=facebook&logoColor=white)](https://facebook.com/nazimunaeem1)
[![Telegram](https://img.shields.io/badge/Telegram-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/IPDial)

### ☕ Support the Development
> "Fuelling innovation one sip at a time. Support the development and help us keep the lines open!"

---

## 🌐 NAT Traversal / TURN Setup

Calls between two ordinary broadband/Wi-Fi connections connect directly (host +
STUN candidates) and never touch a TURN relay. But on **symmetric NAT,
carrier-grade NAT (CGNAT), or UDP-blocking networks** (common on mobile data and
some corporate/campus networks) a direct connection is impossible, and a TURN
relay is required to carry the media — without one, calls fail with one-way or
no audio.

**Default relay: Open Relay Project (metered.ca) — Free plan, 20 GB/month.**

- Sign up at [metered.ca](https://www.metered.ca/) and copy the TURN
  **username** and **password** from the dashboard.
- In DialDuo → **Settings** → **Network** → **NAT Traversal / TURN**:
  - **TURN server** can be set to `staticauth.openrelay.metered.ca:80` (or your own coturn host).
  - Paste your **TURN username** and **TURN password** from the dashboard.
  - Leave username/password blank to skip ICE + TURN entirely (the default for
    accounts that already work fine).
- When a TURN server and username are configured, DialDuo automatically enables
  ICE + TURN across all accounts; only calls that **need** the relay consume
  quota — direct calls connect peer-to-peer. If the 20 GB/month is exhausted,
  only the harder-NAT subset of calls degrades until the monthly reset; direct
  calls are unaffected.

**TURN transport (Advanced):** UDP is the fastest default. On networks that
block UDP outright, switch **TURN Transport** to **TCP** (port 80)
or **TLS** (port 443) to force the relay over a TCP connection that passes more
restrictive firewalls.

**Self-hosting later:** if usage outgrows the free tier, a self-hosted
[coturn](https://github.com/coturn/coturn) server is a drop-in replacement — just
point the same **TURN server / username / password** fields at your own host.

> Note: credentials are stored encrypted at rest using the Android Keystore, the
> same way SIP account passwords are handled.

---

## 📄 License

Distributed under the MIT License. See [LICENSE](LICENSE) for details.
