# Flowlynx Privacy Policy

*Last updated: December 25, 2026*

Flowlynx is an independent, open-source Android browser. **Flowlynx does not collect, sell, or transmit telemetry, analytics, crash reports, or browsing history to the Flowlynx developers.**

## 1. What stays on your device

Flowlynx stores your browser state locally inside Android's private app storage:

- **Workspaces, tabs, shared pins, and preferences** are stored locally in an on-device Room database and DataStore preferences.
- **Session recovery checkpoints** are encrypted locally with keys backed by the Android Keystore before being written to disk.
- **Browsing history, cookies, site data, and workspace-scoped permissions** (camera, microphone, location, notifications) remain on your device and can be cleared from **Settings -> Privacy -> Clear browsing data**.
- **Cloud Backup & Device Transfer exclusions:** Flowlynx's Android backup rules exclude the browser database, preferences, session checkpoints, and Gecko profile directories from Android Auto Backup and device-to-device transfer.

## 2. Private workspaces

- Private workspaces run in isolated, RAM-only sessions (`FLAG_SECURE` is enabled to block screenshots and Android Recents previews).
- Private tabs, history, and cookies are not written to Flowlynx's persistent workspace database and are cleared when the private workspace closes.

## 3. Network connections made by features you use

Because Flowlynx is a web browser, connecting to third-party services happens when you choose to use them:

- **Websites you visit:** Requests go directly from Mozilla GeckoView on your device to the sites you open.
- **Search engines:** Typing a search query in the address bar sends that query to whichever search engine you selected in **Settings -> Search**.
- **Firefox extensions (AMO):** Opening the built-in add-ons catalog or installing an extension contacts Mozilla Add-ons (`addons.mozilla.org`) or the direct HTTPS `.xpi` URL you enter. Installed extensions operate under the permissions you explicitly approve.
- **WebAuthn / Passkeys (`play-services-fido`):** Mozilla GeckoView transitively includes Google's `play-services-fido` library to support Android FIDO2 / WebAuthn passkeys when a website requests hardware or platform passkey authentication. Flowlynx does not include Google Analytics, Firebase, Crashlytics, or advertising SDKs.

## 4. Clean runtime logging

Flowlynx strips verbose and debug logs from packaged Gecko dependency classes at build time (`verifyPackagedGeckoLogs`) and never intentionally logs credentials, tokens, session cookies, or sensitive URLs.

## 5. Contact

Questions or privacy reports can be filed on [GitHub Issues](https://github.com/JorgeAlmeida04/flowlynx/issues).
