# Releasing Baanto

Baanto is not on Google Play (decided 2026-11-20). Each release is a signed APK on GitHub Releases in
`KartikeyDiyewar/baanto`, which Obtainium and Orion Store read. F-Droid's main repository comes later, with a build
without Google Play services and Firebase, which it does not allow. The newest APK is always at
https://github.com/KartikeyDiyewar/baanto/releases/latest/download/baanto.apk , the address the friends' page uses
for "Get Baanto" (`APP_DOWNLOAD_URL`, `docs/server-setup.md` 4.3), so the page needs no new deploy for a release.

Releases are signed on the maintainer's Mac only. `app/build.gradle.kts` reads the keystore settings from
`~/.xpense-release/keystore.properties` (or the Gradle property `app.release.keystoreProperties`). Nothing from that
folder goes into the repository, a log or a chat. Anyone else who builds from source gets an unsigned APK.

From the first public commit on, work and releases happen in a clone of `KartikeyDiyewar/baanto`, with that public
repository as `origin`. A release is built only from a commit `origin` already has, and its tag is made at exactly
that commit, so the APK always matches source anyone can see.

Debug builds have their own app id, `com.baanto.app.debug` (version name ending in `-debug`). The release key is
the same certificate, so without the suffix a debug APK could install over the public app; with it, the two are
separate apps and a debug APK can never replace a release install.

## Steps

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` (the first public release is versionCode 2,
   versionName 0.2.0).
2. Write the release notes in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, and the app's own
   What's new for the new `versionCode` (see "What's new in the app" below), or set it to none.
3. Commit on `main` and push it to `origin` (the public repository). The tree must be clean, with no untracked
   files.
4. Run `scripts/release.sh`. It:
   - stops unless the tree is clean and on `main`, `origin` is `KartikeyDiyewar/baanto`, and `origin` already has
     this commit (`git branch -r --contains HEAD`);
   - checks the link hosts (see "App Links" below) and stops if one does not answer as the app needs;
   - runs the JVM tests (`:parser:test :splits:test :splitwise:test :app:testDebugUnitTest`);
   - builds the signed release (`:app:assembleRelease`) and stops if it comes out unsigned;
   - checks with `apksigner` that the signature is valid and that the signing certificate's SHA-256 is
     `11d2e03bb39f17d8545dd77c073bb2c6f63ca898c42cf42878155bec616f9a8b`, and stops otherwise, before copying anything;
   - writes `build/release/baanto-<versionName>.apk`, `build/release/baanto.apk` (the same file),
     `build/release/SHA256SUMS` and `build/release/latest.json` (see "In-app updates" below);
   - prints the `gh release create v<versionName> ... --target <commit> --notes-file fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
     command, with `--target` set to the full id of the commit it built (`git rev-parse HEAD`), so the tag lands on
     that commit and not on whatever `main` is later. It publishes nothing itself.

   It never prints the keystore password. `GRADLE="<command>"` replaces `./gradlew` if needed.
5. Read the printed command, then run it. `baanto.apk` must be attached to every release: the `latest/download`
   address above depends on that file name. So must `SHA256SUMS` and `latest.json`: the app's update check reads them.

## What's new in the app

From 0.3.3, the first time the app opens after an update, Home shows "Updated to 0.3.3" with See, which opens a sheet
of short notes (design v0.3.3 81, 82). The notes ship inside the app, so they need no network: `ShippedWhatsNew` in
`app/src/main/kotlin/com/expenses/app/ui/screens/home/WhatsNew.kt`, with its lines in
`app/src/main/res/values/strings_whats_new.xml` (a 3D icon, a short title and one plain line each; three, as the design
draws). For each release:

- Write a value like `WhatsNew040` for the new `versionCode` and `versionName`, and point `ShippedWhatsNew` at it, or
  set `ShippedWhatsNew` to null for a release with nothing worth announcing. A unit test (`WhatsNewTest`) fails while
  the notes are for an older version than the build. Keep them plain: never lead with SMS, never name Plus or anything
  paid.
- The notes show only on the version they are written for, only after an update (never after a fresh install), and
  once: the first open claims them (`SettingsRepository.claimWhatsNew`), and the bar goes when Home is left.

## In-app updates

From 0.3.3 the app checks for a new version itself (design v0.3.3 group 09; code in
`app/src/main/kotlin/com/expenses/app/update/`). 0.3.2 has no check, so the first version it can offer in the app is
0.4.0.

- Once a day, while "Check for updates" is on, the app reads
  `https://github.com/KartikeyDiyewar/baanto/releases/latest/download/latest.json` (no API call, so no rate limit).
  `scripts/release.sh` writes it: `{"applicationId", "versionCode", "versionName", "size", "notes"}`, where `notes`
  are the `* ` lines of `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. App update shows them under
  WHAT'S NEW as plain text, at most 8 lines and 500 characters: keep the bullets short.
- An update is offered when `versionCode` is greater than the installed one, `applicationId` is the installed app's
  id (a debug build, `.debug`, is never offered the release app), and the installed app is signed with the release
  certificate (`app.releaseCertSha256` in `gradle.properties`; a build from source signed with another key could never
  install it). The release script stops if that property is not the certificate it checks.
- Nothing downloads until the person taps "Download and install". The app then reads `latest.json` and `SHA256SUMS`
  again, downloads `baanto.apk`, and keeps it only when its SHA-256 is the `baanto.apk` line of `SHA256SUMS` and the
  APK is the offered version of this app, signed like it. Android's installer (a `PackageInstaller` session) then asks
  the person.
- The switch starts off when another app store installed the app (Obtainium, Orion, F-Droid: any installer other than
  Android's package installer, `adb` or the app itself), as those bring the update themselves.
- Never mark a test build "latest": publish it with `--prerelease`, which `releases/latest` skips. A release without
  `latest.json` (the old command) makes every check fail quietly until the next one has it.
- A build without the check (a future F-Droid build) sets `app.updateReleasesUrl` empty: no check, no row, no banner.

### Trying it in a debug build

Debug builds read `http://10.0.2.2:8790/releases` (the Mac, as the emulator sees it), never GitHub. To try the whole
flow, build a second debug APK with a higher `versionCode` (change it locally and do not commit it), then serve a folder
shaped like a release:

```bash
mkdir -p /tmp/baanto-updates/releases/latest/download && cd /tmp/baanto-updates/releases/latest/download
cp <the higher debug APK> baanto.apk
shasum -a 256 baanto.apk > SHA256SUMS
cat > latest.json <<'JSON'
{"applicationId": "com.baanto.app.debug", "versionCode": 8, "versionName": "0.4.1", "size": <bytes>,
 "notes": ["A line of what is new"]}
JSON
cd /tmp/baanto-updates && python3 -m http.server 8790
```

Then App update > Check now finds it, and "Download and install" goes through the download, the check and Android's
install dialog. The debug app has its own id, so a `latest.json` for `com.baanto.app` is never offered to it.

## App Links

Friends' links open in the app only when `assetlinks.json` lists the signing certificate, on every host of the
app's link filter: the link host (`app.linkHost`, `baanto.app`) and the old link host
(`baanto.app`, which serves the moved site, `docs/server-setup.md` 3.4). The page deploy
(`docs/server-setup.md` 4.3) and the moved site's deploy need it in `ANDROID_CERT_SHA256` in colon form:
`11:D2:E0:3B:B3:9F:17:D8:54:5D:D7:7C:07:3B:B2:C6:F6:3C:A8:98:C4:2C:F4:28:78:15:5B:EC:61:6F:9A:8B`.
A new signing key would need both deploys first, and installed apps could not update to an APK signed with it.

`scripts/release.sh` checks this before it builds: both hosts must serve `assetlinks.json` with the app's package
and this certificate, and the old host must send a link on to the link host. Android reads the file when the app is
installed or updated, and on Android 11 and lower one host that fails leaves the app verified for none.

## Where releases are listed

Obtainium, Orion Store and, later, F-Droid: `docs/publishing.md`.
