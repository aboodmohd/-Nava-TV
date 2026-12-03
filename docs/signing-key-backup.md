# Production signing key: generation, storage, backup and recovery

Nava TV's production APK must be signed with a long-term key. Android refuses
to update an installed app with a different certificate, so losing this key
means the next release cannot be installed as an update over the current one.

The Nava TV 1.2.1 production key could not be located, so 1.3.0 introduces a
new production certificate. This document describes how to create and protect
the new key, how to authorize it in the repository, and how to recover from
losing it.

**Everything in this document is executed by the repository owner on their own
machine. No private key, keystore file, password or fingerprint of an
unauthorized key is ever committed to this repository.**

## 1. Current certificate state

| Certificate | SHA-256 fingerprint | Status |
| --- | --- | --- |
| Nava TV 1.2.1 production | `1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10` | Recorded as `legacy` in `release-signers.txt`. Never accepted for a new release |
| Nava TV 1.3.0 production | Assigned by the owner | Added as `active` in `release-signers.txt` by the owner |

The development keystore has its own separate certificate and is never
accepted for a production build. `tests/signing-policy.sh` enforces that.

## 2. Generating the key

Generate the key **outside** the repository and outside any build output
directory. A dedicated location such as `~/.config/nava-tv/keys/` or an
encrypted secrets volume is appropriate.

```sh
mkdir -p ~/.config/nava-tv/keys
chmod 700 ~/.config/nava-tv/keys

keytool -genkeypair \
  -keystore ~/.config/nava-tv/keys/nava-tv-production.p12 \
  -storetype PKCS12 \
  -alias nava \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10950 \
  -dname "CN=Nava TV, OU=Release, O=Nava TV, L=, ST=, C=" \
  -storepass:env NAVA_STORE_PASS \
  -keypass:env NAVA_KEY_PASS
```

Supply the passwords through environment variables rather than on the command
line, so they never appear in shell history or in the process list. Use
separate, long, randomly generated passwords and store them in a password
manager, not in a shell profile.

`-validity 10950` is 30 years. Check the expiry periodically and plan a
rotation well before it.

### Reading the fingerprint

```sh
keytool -list -v \
  -keystore ~/.config/nava-tv/keys/nava-tv-production.p12 \
  -alias nava \
  | grep SHA256
```

`keytool` prints the digest with colons and uppercase letters. The repository
requires the complete 64-character lowercase hexadecimal digest with the
colons removed:

```sh
keytool -list -v \
  -keystore ~/.config/nava-tv/keys/nava-tv-production.p12 \
  -alias nava \
  | awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}'
```

Never accept a shortened fingerprint. The build verifies the complete digest
and rejects anything that is not exactly 64 lowercase hex characters.

## 3. Authorizing the certificate in the repository

The accepted production certificate lives in `release-signers.txt` at the
repository root. It contains public fingerprints only.

Add one `active` line:

```text
active <64-character lowercase sha256 fingerprint> Nava TV v1.3.0 production certificate
```

Then commit that change. The build refuses to produce a production APK until
this line exists, which is the explicit authorization step. Review the diff
before committing: the fingerprint is public, the key is not.

The file must contain exactly one `active` line. A missing file, a malformed
line, a duplicated fingerprint, a shortened or uppercase fingerprint, or two
active signers all stop the release build before any APK is written.

## 4. Storage rules

- Keep the keystore outside the repository and outside `build/`. The
  repository ignores `build/`, and the production keystore is never generated
  by the build at all.
- Restrict the file mode to the owner: `chmod 600` on the keystore.
- Do not add the keystore, its passwords, a `.env` file or a backup archive to
  the repository, a pull request or a release asset.
- `git add` is not a safe filter for secrets. Keep the key in a directory the
  repository does not contain.
- The development key used by `build.sh --dev` is created automatically inside
  `build/dev/` and has a fixed, non-secret, throwaway password. It is a
  development identity only and must never sign a production release.

## 5. Backup and recovery

Treat the production keystore as the most valuable artifact in the project.

- Keep at least two encrypted backups in separate locations, for example an
  encrypted cloud drive and an encrypted offline medium.
- Use a passphrase-encrypted archive. Never store the keystore unencrypted on
  removable media.
- Record where the backups live, when they were last verified, and the
  expected fingerprint next to them.
- Verify a backup by restoring it into a temporary directory and comparing
  the fingerprint:

  ```sh
  keytool -list -v -keystore /path/to/restored.p12 -storepass:env NAVA_STORE_PASS \
    | awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}'
  ```

- Test the restoration procedure at least once per year. An untested backup
  is not a backup.

### If the key is lost

A lost production key cannot be recovered and cannot be re-created: the
certificate is determined by the key pair. Recovery means generating a new
key, authorizing its fingerprint in `release-signers.txt`, and asking every
user to install the new release as a fresh installation. Plan for this by
keeping the backups above.

### Rotating the key

1. Generate the new key and authorize it as `active` in `release-signers.txt`.
2. Build and publish the release signed with the new key.
3. After the release is available, move the previous fingerprint from `active`
   to `legacy` so only one active signer remains.
4. Archive the old key with the same care as the new one, in case an older
   installation still needs a matching signature.

## 6. Emergency migration override

`./build.sh --release` normally verifies the signed APK against the `active`
entry of `release-signers.txt`. There is one explicit override for the
situation where the owner must sign before the authorization line is committed:

```sh
NAVA_RELEASE_KEY_MIGRATION=1 \
NAVA_RELEASE_EXPECTED_SHA256=<64-character lowercase sha256 fingerprint> \
NAVA_RELEASE_KEYSTORE=~/.config/nava-tv/keys/nava-tv-production.p12 \
NAVA_RELEASE_STORE_PASS=... \
./build.sh --release
```

The override requires both variables, validates the fingerprint strictly, logs
a warning that it is active, and still refuses the development certificate.
It never bypasses verification: the signed APK must match the fingerprint the
operator supplied. Use it for a one-off build, then record the fingerprint as
the `active` signer and commit that change so later releases do not depend on
the override.

## 7. Verifying a signed release

```sh
./tests/release-artifact-check.sh build/nava-tv.apk
```

The check confirms the package ID, version name and code, minimum and target
SDK, that the APK is not debuggable, that it carries exactly the one declared
permission, that it is signed by the authorized active certificate, that it is
not signed with the development certificate, and that its version code is
higher than every previously published version code.
