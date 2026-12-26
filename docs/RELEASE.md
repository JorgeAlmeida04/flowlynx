# Flowlynx Release & Signing Guide

Android requires every public APK to be signed with the **same private cryptographic key** across all future updates. If you lose your release keystore, users cannot install updates over an earlier version without uninstalling the app first.

> **Never commit `.jks` or `.keystore` files to Git.** They are ignored in `.gitignore`, and you should keep an encrypted offline backup (for example in a password manager such as Bitwarden, 1Password, or KeePassXC).

---

## 1. Create your permanent release keystore (one-time)

Run this **outside** the repository (for example in `~/flowlynx-keys/`):

```bash
mkdir -p ~/flowlynx-keys && chmod 700 ~/flowlynx-keys

keytool -genkeypair -v \
  -keystore ~/flowlynx-keys/flowlynx-release.jks \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias flowlynx
```

1. Choose a strong **keystore password** and **key password** (save both in your password manager).
2. Fill in your name / organization prompts when asked.
3. Back up `~/flowlynx-keys/flowlynx-release.jks` plus both passwords and the alias (`flowlynx`) in at least two safe places.

---

## 2. Extract your public SHA-256 fingerprint (for README & AppVerifier)

This fingerprint is **public**—users use it in [AppVerifier](https://github.com/soupslurpr/AppVerifier) to verify that an APK was genuinely signed by you:

```bash
keytool -list -v \
  -keystore ~/flowlynx-keys/flowlynx-release.jks \
  -alias flowlynx | grep -E "SHA256:"
```

Copy the `AA:BB:CC:...` value into `README.md` under the Download section.

---

## 3. Build a signed release APK locally (for hardware smoke-testing)

Add these four lines to your local `local.properties` (which is gitignored) — **or** pass them as environment variables:

```properties
flowlynx.keystore.path=/home/YOUR_USER/flowlynx-keys/flowlynx-release.jks
flowlynx.keystore.password=YOUR_KEYSTORE_PASSWORD
flowlynx.key.alias=flowlynx
flowlynx.key.password=YOUR_KEY_PASSWORD
```

Then build and verify:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:verifyPackagedGeckoLogs :app:assembleRelease
```

Install the `arm64-v8a` release APK on your phone and tablet (`adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk`) and smoke-test:
- Cold start & home screen icon label (`Flowlynx`, capitalized)
- Switching adaptive app icons in Settings
- Installing & opening a Firefox extension (`.xpi` / AMO)
- Split screen (portrait & landscape) and Zen Sidebar
- Private workspace isolation (`FLAG_SECURE`)

---

## 4. Configure GitHub Actions automated releases (one-time)

Encode your keystore to base64 (do **not** paste this into any file in the repo):

```bash
base64 -w 0 ~/flowlynx-keys/flowlynx-release.jks
```

In your GitHub repository, open **Settings -> Secrets and variables -> Actions -> New repository secret** and add four secrets:

| Secret Name | Value |
| --- | --- |
| `FLOWLYNX_KEYSTORE_BASE64` | Single-line base64 output from the command above |
| `FLOWLYNX_KEYSTORE_PASSWORD` | Your keystore password |
| `FLOWLYNX_KEY_ALIAS` | `flowlynx` |
| `FLOWLYNX_KEY_PASSWORD` | Your key password |

---

## 5. Cutting a new release

1. Bump `versionCode` (strictly increasing integer) and `versionName` (semver, e.g. `1.0.0`) in `app/build.gradle.kts` and merge to `main`.
2. Push a matching annotated tag:
   ```bash
   git checkout main && git pull
   git tag -a v1.0.0 -m "Flowlynx v1.0.0"
   git push origin v1.0.0
   ```
3. The **Android Release** GitHub Actions workflow builds all three ABI APKs (`arm64-v8a`, `armeabi-v7a`, `x86_64`), runs unit tests + Lint + `verifyPackagedGeckoLogs`, verifies every APK with `apksigner`, generates `SHA256SUMS.txt`, and opens a **draft GitHub Release**.
4. Review the draft release notes, download and sanity-check the `arm64-v8a` APK if desired, then click **Publish release**.
