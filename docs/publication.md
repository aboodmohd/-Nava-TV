# Manual publication procedure for Nava TV 1.3.0

These commands are for the repository owner. Nothing in this document was
executed by the release preparation work: no push, merge, tag, release or
upload was performed.

Repository: `https://github.com/aboodmohd/-Nava-TV`
Release: `v1.3.0`, package `tv.nava.home`, version code 3

## Read this first: the development branch must not be pushed

The preparation work was developed on the local branch
`development/launcher-stability`. **Do not push that branch and do not merge
it directly.** Its history still contains private information that the
published repository has never exposed.

Verified facts about the branch:

- 10 of its 30 commits contain the physical TV's wireless ADB endpoint
  `[REDACTED]` in the committed tree. It was introduced in
  `2c74023` and removed in `8e639bf`, so it survives in the ancestry.
- Two further commits contain the local emulator serial `[REDACTED]`.
- The current tree of the branch is clean, and `main`, `v1.2.0` and `v1.2.1`
  never contained the endpoint.
- The remote has only `refs/heads/main` plus the tags `v1.2.0` and `v1.2.1`.
  The development branch was never published, so pushing it now would be the
  first time that endpoint becomes public.

The history is not rewritten, because rewriting published history is riskier
than leaving an unpublished branch behind. Instead, section 4 publishes a new
forward-only lineage that starts from `main` and carries the verified tree
without the private ancestry.

## 0. Prerequisites

- The working tree is clean and contains the verified Phase 6 commits.
- A production signing key exists outside the repository, generated as
  described in `docs/signing-key-backup.md`.
- The Android SDK build layout is available at `~/.local/share/nava-build`
  (or set `NAVA_BUILD_TOOLS`).
- `apksigner`, `zipalign` and `aapt2` are reachable from that layout.
- Your own Git author identity is configured. The preparation commits use the
  placeholder `YOUR_GITHUB_NAME <YOUR_GITHUB_EMAIL>`, which must not appear in
  the published history.

## 1. Review the prepared commits

```sh
cd ~/nava-tv
git status
git log --oneline main..development/launcher-stability
git diff main..development/launcher-stability --stat
```

Confirm that the diff contains no binaries, no keystore, no evidence directory
and no private address:

```sh
git grep -nE '(192\.168\.[0-9]+\.[0-9]+|emulator-[0-9]{4}|10\.[0-9]+\.[0-9]+\.[0-9]+)' \
  development/launcher-stability -- || echo "clean"
```

## 2. Authorize the production certificate

```sh
FINGERPRINT=$(keytool -list -v \
  -keystore ~/.config/nava-tv/keys/nava-tv-production.p12 \
  -alias nava \
  | awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}')

printf 'active %s Nava TV v1.3.0 production certificate\n' "$FINGERPRINT" \
  >> release-signers.txt
```

Review `release-signers.txt` by hand. It must contain exactly one `active`
line and the full 64-character lowercase digest. Then commit it on the
development branch:

```sh
git add release-signers.txt
git commit -m "chore: authorize the Nava TV v1.3.0 production certificate"
```

## 3. Build and verify the production APK

The keystore lives outside the repository. Passwords are entered at the
prompt, not on the command line:

```sh
export NAVA_RELEASE_KEYSTORE=~/.config/nava-tv/keys/nava-tv-production.p12
export NAVA_RELEASE_KEY_ALIAS=nava
./build.sh --release
```

If `NAVA_RELEASE_STORE_PASS` is not already exported, `build.sh` prompts for
it without echo. The build stops with an error if the signed certificate does
not match the authorized `active` fingerprint, and it refuses the development
certificate.

The result is `build/nava-tv.apk`.

```sh
./tests/release-artifact-check.sh build/nava-tv.apk
```

Every check must pass. The command prints the size, the SHA-256 digest and
the certificate fingerprint; copy those values into the release notes.

```sh
cd build
sha256sum nava-tv.apk > SHA256SUMS
cd ..
cat build/SHA256SUMS
```

## 4. Publish a clean forward-only lineage

The published branch must start from `main` and contain the verified tree as
a single new commit, so that the private development ancestry is never
published.

```sh
cd ~/nava-tv
git fetch origin
git checkout -b release/1.3.0 origin/main

# Copy the verified tree from the development branch without its history.
git checkout development/launcher-stability -- .
git add -A
git status
```

Review `git status` carefully before committing. Every entry must be a source
file, test, document, workflow or `.gitignore` change. The build output
directory is ignored and must not appear.

Confirm the resulting tree is identical to the verified one:

```sh
git diff --stat development/launcher-stability
```

The output must be empty. Then commit with your own identity:

```sh
git commit -m "feat: release Nava TV 1.3.0"
```

Confirm the new commit contains no private address:

```sh
git grep -nE '(192\.168\.[0-9]+\.[0-9]+|emulator-[0-9]{4}|10\.[0-9]+\.[0-9]+\.[0-9]+)' \
  release/1.3.0 -- || echo "clean"
```

Push the clean branch:

```sh
git push -u origin release/1.3.0
```

Then merge it into `main` through the GitHub pull request UI, or locally:

```sh
git checkout main
git pull --ff-only origin main
git merge --no-ff release/1.3.0
git push origin main
```

The published history is now `main` plus one new commit, and the private
development branch stays local.

## 5. Tag the release

```sh
git checkout main
git tag -a v1.3.0 -m "Nava TV 1.3.0"
git push origin v1.3.0
```

Confirm the tag points at the merged commit and that the tagged commit is the
same commit the APK was built from:

```sh
git rev-parse v1.3.0^{commit}
git rev-parse HEAD
```

## 6. Create the GitHub release and upload the APK

Use the GitHub web UI or the CLI, whichever you prefer. With the CLI:

```sh
gh release create v1.3.0 \
  build/nava-tv.apk \
  build/SHA256SUMS \
  --title "Nava TV 1.3.0" \
  --notes-file docs/releases/v1.3.0/release-notes.md
```

The release description must state that this release uses a new signing
certificate and that existing 1.2.1 users must uninstall before installing,
because uninstalling removes their saved favorites and appearance.

## 7. Confirm the published artifact

```sh
gh release view v1.3.0 --json tagName,assets
gh release download v1.3.0 --pattern nava-tv.apk --dir /tmp/nava-tv-check
sha256sum /tmp/nava-tv-check/nava-tv.apk
```

The digest must match the value from section 3.

## 8. Optional install check on a TV

```sh
adb uninstall tv.nava.home
adb install build/nava-tv.apk
adb shell cmd package set-home-activity --user 0 tv.nava.home/.MainActivity
```

Uninstalling 1.2.1 removes its local preferences. Recreate favorites,
appearance and region after the upgrade.

## 9. Rotate the TV's wireless debugging access

The TV was connected over wireless ADB during development, and its endpoint
appeared in the unpublished development history described above. Publishing
the clean lineage keeps that endpoint out of the public repository, but the
device itself should still stop accepting unauthenticated debugging.

On the TV:

1. Open **Settings → Device preferences → Developer options**.
2. Turn **Wireless debugging** off.
3. Turn **USB debugging** off if it is not needed.
4. On the developer computer, run `adb kill-server && adb start-server` to drop
   the cached connection, and remove the old pairing entry if one was set:
   `adb mdns services` lists any remaining pairing.
5. When wireless debugging is needed again, enable it on the TV and pair
   again from a fresh confirmation dialog.

## 10. Optional: replace the published screenshots

`docs/images/home.webp`, `docs/images/quick-settings.webp` and
`docs/images/search.webp` were captured from the physical TV and are already
public in `main` and `v1.2.1`. They show the installed app inventory, the
selected region and the capture date and time.

They contain no credentials, but if a public capture without a real app
inventory is preferred, retake them on a clean emulator or TV profile and
commit the replacement in the same clean lineage before section 4 is run.
This is a presentation choice, not a security blocker: no private address,
serial or key appears in them.

## What was intentionally not done

The release preparation work did not run any command in sections 4, 5, 6, 7
or 8, and did not upload any artifact. It also did not create a tag, a remote
branch or a pull request, and it did not modify the physical TV's production
installation.
