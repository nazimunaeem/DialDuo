# DialDuo Release Notes

## v2.1.7

### Highlights
- **32-bit ARM Support**: Added the `armeabi-v7a` PJSIP 2.5 native library alongside `arm64-v8a` (with BCG729, OpenSL ES, Android JNI audio, SRTP, and IPv6) so the single universal APK works on both 64-bit and 32-bit Android devices.
- **SIP Transport Exhaustion Fix**: Fixed `PJ_ETOOMANY` (`70010`) and `PJSIP_EUNSUPTRANSPORT` (`171060`) retry loops by reusing open native transports, avoiding unused transport recreation on network changes, automatically recycling the PJSIP endpoint before hitting the 8-slot ceiling, and aborting cleanly instead of creating transportless accounts.
- **Mobile Data / NAT64 Compatibility**: Added 464XLAT/NAT64 detection, automatic IPv6 NAT64 upgrade/fallback on rewritten `183 Session Progress` SDP/Contact headers, and cleaner IPv4/IPv6 media alignment on mobile data.
- **AmarIP & Webvoice Offline Missed-Call CDR Sync**: Added `/api/mobile/login` fallback with browser headers, broader token/JSON/timestamp parsing, proxy-based URL resolution, a wider UTC+6-safe query window (`per_page=100`), quick retry on failed fetches, triggers on re-registration and Doze wakeups, and `[CDR]` diagnostic lines in the SIP log.
- **Test & UI Fixes**: Resolved duplicate unit test overloads and fixed the Center Swipe chevron wave wrapping at phase 0.

## v2.1.6

### Highlights
- **Center Swipe Call Style Polish**: Grouped the Message and Decline buttons closer to the center Answer button, removed rounded drop shadows and expanding halo fills in favor of flat transparent circular controls with crisp borders, and upgraded the upward swipe cue to a staggered five-arrow traveling wave animation (with matching Call Style settings preview).

## v2.1.5

### Highlights
- **Two New Incoming Call Styles**: Added **Swipe Buttons** (red and green rounded buttons supporting any-direction swipe with breathing pulse rings and haptics) and **Center Swipe** (larger green center button with rising chevrons to swipe up and answer, tap red to decline, or tap Message for quick-reply SMS handoff).
- **SIM Call Forwarding Detection**: Flagged forwarded SIM calls in the call screen, incoming call UI, call history, and Contact Details.
- **IPv6 / NAT64 SIP Audio Fix**: Aligned SIP media IPv6 configuration with the active transport to resolve `PJ_EAFNOTSUP` / `488` call setup failures on IPv6-only and NAT64 networks, with expanded local SIP logging.
- **SIP Notification & Docs Polish**: Updated SIP service notification with live per-line status indicators (green registered, amber registering, red unavailable) and refreshed the README and Privacy Policy.

## v2.1.4.0.1

### Highlights
- **Privacy & Dependency Cleanup**: Removed Firebase/FCM push dependencies, unused Google build plugins, and stale Firebase config for a leaner local-first build.
- **Documentation & CI Fixes**: Updated README and Privacy Policy to match direct SIP signaling without Google/Firebase push relays, and hardened GitHub Actions build and release workflows.

## v2.1.4

### Highlights
- **SIP Connectivity & Server-Down Recovery**: Fixed SIP registration stalls and socket leaks across internet drops, Wi-Fi ↔ Mobile Data handovers (including mid-call switches), unexpected TCP/TLS disconnects, DNS lookup stalls, and temporary server outages with clearer status messages and non-destructive retry backoff.
- **SIP Engine Concurrency & Reliability**: Fixed "SIP engine busy" contention during call setup, audio routing, and concurrent account updates so dialing and registration recovery remain responsive.
- **Privacy & Dependency Cleanup**: Removed Firebase/FCM push notification dependencies and unnecessary Google build plugins for a leaner local-first build, and fixed Gradle/CI release workflows.

## v2.1.3

### Highlights
- **Call Recording & Audible Announcement**: Fixed auto-recording across all SIP accounts and consecutive/multi-call sessions, added high-contrast active/pending recording colors, included line name and phone number in recording filenames, and added an audible **"This call is now being recorded"** voice announcement heard by all call participants (configurable in **Settings → Recording**).
- **SIP Registration & SIM Balance Reliability**: Improved SIP registration handling and added blinking header indicators when SIM balance sessions expire, alongside smoother Grameenphone balance loading and dismissible Home/Balance banners.
- **Privacy Policy & Menu Polish**: Restored always-visible Exit in the main menu, removed transient call-duration pills, and strengthened both the in-app Privacy Policy and repository documentation to cover encryption, cloud-backup exclusions, opt-in TrueName/carrier integrations, call-recording voice disclosures, and minimal permissions.

## v2.1.2

### Highlights
- **Glass Themes & Dialpad Polish**: Set **Auto Glass** as the default theme, added high-contrast frosted backdrops for dialpad digits and controls over background content, and enabled 0% transparency (fully opaque) dialpad sheets.
- **Calling, Volume Silence & Notifications**: Volume Up/Down/Mute buttons now immediately silence incoming ringing and vibration for SIP and SIM calls without changing ringtone volume or re-ringing, and duplicate missed-call notifications for SIM calls were removed so only system Call Management notifies.
- **Caller History & Header Balances**: Highlighted TrueName-resolved entries with TrueName accent borders in Call History, simplified expired-SIM badges in the top balance header, and improved session persistence and automated release builds.

## v2.1.1

### Highlights
- **In-Call Layout & Controls**: Moved the secondary held-call Swap & Conference row below the active call card, renamed Merge to **Conference** with high-contrast dark-theme visibility, bolded conference participant names and numbers, removed the **More** drawer and placed **Hold** directly in its slot, and updated the audio route button to display the next route that tapping it will activate.
- **SIM Call End Reliability**: Fixed post-hangup crashes and foreground-service lifecycle transitions, removed the unreadable call-ended flash overlay, and ensured calls initiated from DialDuo return to the originating DialDuo screen while incoming calls answered over other apps return cleanly to that app.
- **Robi Balance Status**: Marked Robi balance temporarily unavailable in the UI while OTP authentication is under maintenance.

## v2.1.0

### Highlights
- **Balance Tab**: Track SIP account balances alongside Banglalink, Grameenphone, Robi, Airtel/Cirkle, and Teletalk SIM balances in one unified, reorderable grid, with MNP-compatible number support and instant return to the Balance tab after SIM sign-in.
- **Liquid Glass Themes**: Switch between Quartz (light) and Obsidian (dark) glass modes manually or automatically with system theme, featuring blurred call-screen backdrops, touch-isolated overlays, and frosted blurred-edge buttons across the dialer and call UI.
- **Updates & Sharing**: Improved reliable in-app APK update checking/installation and added a quick Share App action in the menu, Settings, and About screens.

## v2.0.1

### Highlights
- **Main Menu Refresh**: Added full-width **All Settings** above Exit, renamed **Call Scheduler**, removed the redundant Accounts grid tile, and added quick shortcuts for **Theme**, **Call Style**, and **Dialer Style**.
- **Call Scheduler Polish**: Fixed the Exact Alarm permission banner so it updates immediately after enabling permission, and updated contact selection to **Select Contact** with inline permission prompt when needed.
- **Call History & Statistics**: Added universal and per-contact call statistics charts, all-time missed/incoming/outgoing call filters, Contact Details navigation from the history modal header, and an expandable Call History section inside Contact Details.

## v2.0.0

### Highlights
- **DialDuo Rebrand & Logo**: New adaptive launcher icon and two-tone **DialDuo** wordmark across the app.
- **Redesigned Contacts Tab**: Clean contact rows showing avatar, name, and dial button, with inline card expansion for multi-number contacts.
- **Dedicated Contact Details Screen**: Full contact view with photo, labeled phone numbers, copy/dialpad/SMS actions, auto-detected third-party calling apps (WhatsApp, Telegram, Google Meet, etc.), system Contacts editor integration, and confirmed in-app deletion.
- **Instant Contact Sync**: Real-time contact provider observer and foreground resume sync so newly added or edited contacts appear right away.
- **SMS, Call History & Statistics**: Send SMS from Contact Details, long-press history menu, or the single-line history modal bar; inspect all-time missed/incoming/outgoing calls, tap modal headers to jump to Contact Details, view per-contact call history, and open universal or per-contact call statistics charts.
- **In-App APK Updates**: Download and install signed GitHub release APKs directly from the update prompt or Settings.
- **SIM Call Proximity & Permissions**: Fixed proximity sensor wake lock during SIM calls, removed unnecessary restricted permission prompts on launch, and added an interactive live dialer preview in Dialpad Style settings.
