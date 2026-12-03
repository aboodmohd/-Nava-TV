# Security policy

## Supported versions

| Version | Supported |
| --- | --- |
| 1.3.0 | Yes |
| 1.2.1 | Security fixes only, and only if they do not require a new certificate |

Nava TV 1.3.0 is signed with a new production certificate. See
[docs/signing-key-backup.md](docs/signing-key-backup.md) for why, and
[docs/releases/v1.3.0/release-notes.md](docs/releases/v1.3.0/release-notes.md)
for the fresh-install requirement.

## Reporting a vulnerability

Please report security issues privately to the repository owner through
GitHub's private vulnerability reporting on
[the repository](https://github.com/aboodmohd/-Nava-TV), or through the
repository's Security tab. Do not open a public issue for a vulnerability that
has not been addressed.

Include the device model, Android version, Nava TV version, the steps that
reproduce the problem and what an attacker gains. You should get an
acknowledgement within a few days and an assessment of the report shortly
after.

## Security properties of the application

Nava TV is a local launcher with no network capability of its own.

- **Permissions.** The application requests exactly one permission,
  `ACCESS_NETWORK_STATE`, so Quick Settings can show whether the TV is on
  Wi-Fi or Ethernet. It does not request `INTERNET`,
  `QUERY_ALL_PACKAGES`, storage, location or account permissions.
- **Package visibility.** App discovery uses the `<queries>` element with
  explicit Leanback and launcher intent patterns rather than broad package
  access.
- **Exported components.** Only `MainActivity` is exported, because Android
  requires a launcher to advertise the Home role. It handles no external data:
  an incoming intent's data is ignored.
- **External intents.** Launching another app goes through a guarded path that
  handles a missing or denied handler. Settings panels are opened with
  explicit, version-appropriate actions.
- **Preferences.** Favorites, appearance, region and any saved playlist URL are
  stored in the app's private preferences with their original types. A value
  stored with an unexpected type or an out-of-range number falls back to a
  safe default. The stored playlist URL must be an `http` or `https` URL
  before it is accepted.
- **No telemetry.** There is no analytics, telemetry, crash reporting or
  advertising SDK, and nothing is uploaded.
- **Backups.** `android:allowBackup="false"`, so app data is not copied to
  another device.
- **Background work.** The catalog uses one bounded discovery executor and
  delivers results on the main thread. The activity shuts the loader down and
  closes the repository in `onDestroy`.

## Release signing

- The production signing key is held outside the repository. No private key,
  keystore file or password is committed.
- The certificate accepted for a production release is the single `active`
  entry of `release-signers.txt`. Changing it is an explicit, reviewable
  commit.
- `./build.sh --release` refuses to produce an APK unless the signed
  certificate matches the authorized fingerprint. A missing, malformed or
  ambiguous authorization file stops the build before any APK is written.
- The development certificate is refused for production builds, including
  when the emergency migration override is enabled.
- `tests/signing-policy.sh` covers these rules with positive and negative
  cases, and `tests/release-artifact-check.sh` verifies a release APK before
  publication.

## Build integrity

- The build uses a pinned JDK 21, Android SDK Platform 34, Build Tools
  34.0.0 and R8 8.13.17. `tests/ci-toolchain.sh` verifies the tool
  fingerprints and `tests/ci-download-deps.sh` verifies the SHA-256 of the
  R8 artifact before it is used.
- The application has no third-party runtime dependencies. The only build
  inputs are the Android platform jar, the Android build tools and R8.
