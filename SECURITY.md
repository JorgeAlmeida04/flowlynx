# Security Policy

## Supported Versions

Security fixes are released for the latest stable version of Flowlynx on `main` and GitHub Releases.

| Version | Supported |
| --- | --- |
| `1.0.x` (latest) | Yes |
| Older releases | No |

## Reporting a Vulnerability

Please **do not** report security vulnerabilities in public GitHub issues.

1. Use GitHub's **Private Vulnerability Reporting** (**Security -> Advisories -> Report a vulnerability**) on this repository whenever enabled.
2. Include the Flowlynx version, Android version, device model, and clear steps to reproduce (or a minimal proof of concept).
3. Please avoid including personal credentials, auth tokens, or private browsing URLs in your report.

We aim to acknowledge reports promptly and coordinate a fix before public disclosure.

## Engine & Upstream Vulnerabilities

Flowlynx embeds **Mozilla GeckoView** and tracks upstream Mozilla stable and security dot-releases daily via automated CI checks. Security vulnerabilities inside Gecko itself should also be reported through [Mozilla's Security Bug Bounty Program](https://www.mozilla.org/en-US/security/bug-bounty/).

## Verifying Official Releases

Official APKs from GitHub Releases are signed with our permanent release key. Verify the APK signing certificate fingerprint with [AppVerifier](https://github.com/soupslurpr/AppVerifier):

```text
A9:15:93:E0:54:84:5C:D5:8D:FC:C6:7C:59:5D:47:49:8C:B2:B9:BB:5F:83:95:CC:F8:0E:54:EF:15:5E:AB:A9
```
