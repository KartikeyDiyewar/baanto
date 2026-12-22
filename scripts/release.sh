#!/usr/bin/env bash
# Builds the signed Baanto release APK for GitHub Releases (docs/releasing.md). Run from anywhere, on the
# maintainer's Mac only: the signing key lives outside the repository (app/build.gradle.kts, "Release signing").
#
#   scripts/release.sh
#
# Steps: checks for a clean tree on main whose commit is already on the public repository (origin), checks that the
# link hosts serve what the app's App Links need, runs the JVM tests, builds the signed release, checks with apksigner that the APK is signed with the release certificate (stops
# otherwise), copies it to build/release/baanto-<versionName>.apk and build/release/baanto.apk, writes
# build/release/SHA256SUMS and build/release/latest.json (what the app's update check reads, docs/releasing.md "In-app
# updates") and prints the gh command that publishes them, tagged at exactly that commit.
# It never reads, prints or copies the keystore or its password; Gradle reads them itself.
#
# Environment (optional): JAVA_HOME, ANDROID_HOME, and GRADLE, the command that runs Gradle (default ./gradlew).
set -euo pipefail

# SHA-256 of the certificate releases are signed with (public). With colons, it is the value ANDROID_CERT_SHA256 of
# the friends' page needs for App Links (docs/releasing.md).
EXPECTED_CERT_SHA256="11d2e03bb39f17d8545dd77c073bb2c6f63ca898c42cf42878155bec616f9a8b"
REPO="KartikeyDiyewar/baanto"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
read -r -a GRADLE_CMD <<<"${GRADLE:-./gradlew}"

die() {
  echo "release: $*" >&2
  exit 1
}

# 1. A clean tree on main, already pushed to the public repository, so the APK is exactly a commit anyone can see.
branch="$(git rev-parse --abbrev-ref HEAD)"
[ "$branch" = "main" ] || die "on branch '$branch': releases are built from main"
[ -z "$(git status --porcelain)" ] || die "the working tree has changes or untracked files: commit or stash them first"
origin="$(git remote get-url origin 2>/dev/null)" || die "no remote 'origin': releases are made from a clone of $REPO"
case "$origin" in
  *"github.com:$REPO"|*"github.com:$REPO.git"|*"github.com/$REPO"|*"github.com/$REPO.git") ;;
  *) die "origin is $origin, not $REPO: releases are made from a clone of the public repository" ;;
esac
git fetch --quiet origin || die "cannot fetch origin"
[ -n "$(git branch -r --contains HEAD --list 'origin/*')" ] || die "origin does not have this commit yet: push main first"
commit="$(git rev-parse --short HEAD)"
fullCommit="$(git rev-parse HEAD)"

# 2. The version, from app/build.gradle.kts.
versionName="$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)"[[:space:]]*$/\1/p' app/build.gradle.kts | head -n 1)"
versionCode="$(sed -n 's/^[[:space:]]*versionCode = \([0-9][0-9]*\)[[:space:]]*$/\1/p' app/build.gradle.kts | head -n 1)"
[ -n "$versionName" ] && [ -n "$versionCode" ] || die "cannot read versionName and versionCode from app/build.gradle.kts"
[[ "$versionName" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "versionName '$versionName' is not like 1.2.3"
notes="fastlane/metadata/android/en-US/changelogs/$versionCode.txt"
echo "release: Baanto $versionName (versionCode $versionCode) from $commit"

# 3. App Links (docs/releasing.md, docs/server-setup.md 3.4): every host of the app's link filter must already serve
# assetlinks.json for this package and certificate. Android reads it when the app is installed or updated, and on
# Android 11 and lower one host that fails leaves the app verified for none. The old link host must also send a link
# on to the link host.
prop() { sed -n "s/^$1=\(.*\)\$/\1/p" gradle.properties | head -n 1 | tr -d '[:space:]'; }
appId="$(prop 'app\.applicationId')"
linkHost="$(prop 'app\.linkHost')"
[ -n "$appId" ] && [ -n "$linkHost" ] || die "cannot read app.applicationId and app.linkHost from gradle.properties"
[[ "$linkHost" =~ ^[a-z0-9.-]+$ ]] || die "app.linkHost '$linkHost' is not a host name"
oldLinkHost="$(prop "app\.oldLinkHost\.${linkHost//./\\.}")"
[ -z "$oldLinkHost" ] || [[ "$oldLinkHost" =~ ^[a-z0-9.-]+$ ]] || die "the old link host '$oldLinkHost' is not a host name"
# The app's update check offers an update only to an app signed with app.releaseCertSha256: it must be this certificate.
appCert="$(prop 'app\.releaseCertSha256')"
[ "$appCert" = "$EXPECTED_CERT_SHA256" ] ||
  die "app.releaseCertSha256 in gradle.properties is '$appCert', not the release certificate $EXPECTED_CERT_SHA256"
certColons="$(printf '%s' "$EXPECTED_CERT_SHA256" | tr 'a-f' 'A-F' | sed 's/../&:/g; s/:$//')"
for host in "$linkHost" "$oldLinkHost"; do
  [ -n "$host" ] || continue
  links="$(curl -fsS --max-time 20 "https://$host/.well-known/assetlinks.json")" ||
    die "https://$host/.well-known/assetlinks.json does not answer: deploy the link page (and the moved site) first"
  printf '%s' "$links" | grep -Fq "\"$appId\"" ||
    die "https://$host/.well-known/assetlinks.json does not name the package $appId"
  printf '%s' "$links" | tr 'a-f' 'A-F' | grep -Fq "$certColons" ||
    die "https://$host/.well-known/assetlinks.json does not list the release certificate $certColons"
done
probe="AAAAAAAAAAAAAAAAAAAAAAAA" # the shape of a token; no such link exists
page="$(curl -sS -o /dev/null --max-time 20 -w '%{http_code}' "https://$linkHost/pay/$probe")" || die "https://$linkHost does not answer"
[ "$page" = "200" ] || die "https://$linkHost/pay/<token> answers $page, not the link page"
if [ -n "$oldLinkHost" ]; then
  moved="$(curl -sS -o /dev/null --max-time 20 -w '%{http_code} %{redirect_url}' "https://$oldLinkHost/pay/$probe")" ||
    die "https://$oldLinkHost does not answer"
  [ "$moved" = "302 https://$linkHost/pay/$probe" ] ||
    die "https://$oldLinkHost/pay/<token> answers '$moved', not a 302 to https://$linkHost/pay/<token> (npm run deploy:moved)"
fi
echo "release: link hosts checked ($linkHost${oldLinkHost:+, old host $oldLinkHost})"

# 4. Tests, then the signed release. The old output goes first, so a stale signed APK can never be picked up.
"${GRADLE_CMD[@]}" :parser:test :splits:test :splitwise:test :app:testDebugUnitTest
rm -rf app/build/outputs/apk/release
"${GRADLE_CMD[@]}" :app:assembleRelease
apk="app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$apk" ]; then
  [ -f "app/build/outputs/apk/release/app-release-unsigned.apk" ] &&
    die "the APK is unsigned: the release keystore was not found (app/build.gradle.kts, \"Release signing\")"
  die "no APK at $apk"
fi

# 5. The signature: valid, and made with the release certificate only.
apksigner="$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n 1)"
[ -n "$apksigner" ] && [ -x "$apksigner" ] || die "apksigner not found under $ANDROID_HOME/build-tools"
certs="$("$apksigner" verify --print-certs "$apk")" || die "apksigner says the signature of $apk is not valid"
digests="$(printf '%s\n' "$certs" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: \([0-9a-fA-F]*\)$/\1/p' |
  tr 'A-F' 'a-f' | sort -u)"
[ -n "$digests" ] || die "apksigner printed no certificate SHA-256 for $apk"
if [ "$digests" != "$EXPECTED_CERT_SHA256" ]; then
  echo "release: expected certificate SHA-256 $EXPECTED_CERT_SHA256" >&2
  printf 'release: the APK is signed with %s\n' $digests >&2
  die "wrong signing certificate: nothing was copied"
fi
echo "release: signature checked (certificate SHA-256 $EXPECTED_CERT_SHA256)"

# 6. The files to publish.
out="build/release"
mkdir -p "$out"
rm -f "$out"/baanto*.apk "$out/SHA256SUMS" "$out/latest.json"
cp "$apk" "$out/baanto-$versionName.apk"
cp "$apk" "$out/baanto.apk"
(cd "$out" && shasum -a 256 "baanto-$versionName.apk" baanto.apk >SHA256SUMS)
echo "release: wrote $out/baanto-$versionName.apk, $out/baanto.apk and $out/SHA256SUMS:"
sed 's/^/  /' "$out/SHA256SUMS"

[ -f "$notes" ] || echo "release: warning: $notes is missing; write the release notes there before publishing" >&2

# latest.json: what the app's daily update check reads from releases/latest/download/ (docs/releasing.md, "In-app
# updates"). The app id, the version, the APK's size and, as "notes", the bullet lines ("* ...") of the release notes,
# which App update shows under WHAT'S NEW (at most 8 lines and 500 characters; the app cuts the rest). Run it again after
# changing the notes: latest.json is written from them.
command -v python3 >/dev/null || die "python3 is needed to write $out/latest.json"
size="$(wc -c <"$out/baanto.apk" | tr -d '[:space:]')"
python3 -I - "$out/latest.json" "$appId" "$versionCode" "$versionName" "$size" "$notes" <<'PY'
import json, os, sys
out, app_id, code, name, size, notes = sys.argv[1:]
lines = []
if os.path.isfile(notes):
    with open(notes, encoding="utf-8") as f:
        text = [l.strip() for l in f.read().splitlines()]
    bullets = [l[2:].strip() for l in text if l.startswith(("* ", "- "))]
    lines = [l for l in (bullets or text[:1]) if l]
with open(out, "w", encoding="utf-8") as f:
    json.dump({"applicationId": app_id, "versionCode": int(code), "versionName": name, "size": int(size), "notes": lines},
              f, ensure_ascii=False, indent=2)
    f.write("\n")
chars = sum(len(l) for l in lines)
if len(lines) > 8 or chars > 500:
    print(f"release: warning: the notes have {len(lines)} lines and {chars} characters; the app shows 8 lines and 500 "
          "characters", file=sys.stderr)
PY
echo "release: wrote $out/latest.json:"
sed 's/^/  /' "$out/latest.json"

# 7. Publishing is a separate, deliberate step.
cat <<EOF

To publish, from $ROOT:

  gh release create v$versionName \\
    $out/baanto-$versionName.apk $out/baanto.apk $out/SHA256SUMS $out/latest.json \\
    --repo $REPO --target $fullCommit --title "Baanto $versionName" \\
    --notes-file $notes

Keep baanto.apk, SHA256SUMS and latest.json on every release: the app's update check reads them from the newest
one. A test build is published with --prerelease, which releases/latest skips, so no app is offered it.
EOF
