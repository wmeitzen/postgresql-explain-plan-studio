# Building PostgreSQL Explain Plan Studio

## Requirements

- JDK 17 or newer (`java`, `javac`, and `jpackage` on `PATH` for packaged builds)
- Apache Maven 3.9+ (or the Maven Wrapper: `mvnw` / `mvnw.cmd`)

## Run from source

```powershell
.\mvnw.cmd -q compile exec:java
```

```bash
./mvnw -q compile exec:java
```

```powershell
.\mvnw.cmd test
```

```bash
./mvnw test
```

## Day-to-day development watch (optional)

On Windows, from the repo root:

```powershell
# Terminal 1 -- keep running while developing
.\scripts\dev-watch.ps1

# Terminal 2 -- launch when you want to test
.\scripts\dev-run.ps1

# Optional: trigger a rebuild by hand
# New-Item -ItemType File -Path RECOMPILENOW -Force
```

On Linux, after JDK 17 and `rsync` are installed, `./scripts/dev-watch.sh` syncs from a host share when present (for example VMware HGFS) into `~/peps`, does an initial compile, then watches for changes / `RECOMPILENOW`. In a second terminal:

```bash
cd ~/peps
./scripts/dev-run.sh
```

For a checkout that already lives only on the VM disk (no Windows share), the same `./scripts/dev-watch.sh` runs in local-only mode.

Optional boot autostart helpers live under `scripts/install-dev-sync-autostart.sh`.

## Package with bundled runtime (jpackage)

Requires JDK 17+ with `jpackage` on `PATH`.

### Windows

For the setup `.exe` installer, also install [WiX Toolset](https://wixtoolset.org/) so `candle` / `light` are on `PATH`. Without WiX, the portable zip still builds; the `.exe` step warns and is skipped. Force-skip the installer with `-Djpackage.skip.exe=true`.

```powershell
.\mvnw.cmd -P jpackage -DskipTests verify
```

Outputs:

- `target/jpackage/PostgreSQLExplainPlanStudio/PostgreSQLExplainPlanStudio.exe` (portable app image)
- `target/PostgreSQLExplainPlanStudio-<version>-windows-x64.zip`
- `target/PostgreSQLExplainPlanStudio-<version>-windows-x64-installer.exe` (WiX installer, when WiX is available)

### Ubuntu / Linux

Build the published `linux-x64` zip on **Ubuntu 20.04** (not a newer host) so it stays runnable on 20.04+:

```bash
sudo apt update
sudo apt install -y openjdk-17-jdk rsync fakeroot
jpackage --version

./mvnw -P jpackage -DskipTests verify

# .deb from the verified app-image (dev-release.ps1 does this automatically)
jpackage --type deb \
  --app-image target/jpackage/PostgreSQLExplainPlanStudio \
  --dest target \
  --name PostgreSQLExplainPlanStudio \
  --app-version "$(grep -oP '(?<=<jpackage.appVersion>)[^<]+' pom.xml | head -1)" \
  --linux-package-name postgresql-explain-plan-studio \
  --linux-shortcut
```

Outputs:

- `target/jpackage/PostgreSQLExplainPlanStudio/bin/PostgreSQLExplainPlanStudio`
- `target/PostgreSQLExplainPlanStudio-<version>-linux-x64.zip`
- `target/*.deb` (renamed by `dev-release.ps1` to `PostgreSQLExplainPlanStudio-<version>-linux-x64.deb`)

The `.deb` is built on **Ubuntu 20.04** (glibc ≤ 2.31) so the bundled launcher runs on 20.04+. After jpackage, `scripts/linux-deb-widen-depends.sh` rewrites `Depends` so **one** `.deb` installs with `apt` on Ubuntu 20.04 through current.

```bash
./target/jpackage/PostgreSQLExplainPlanStudio/bin/PostgreSQLExplainPlanStudio
# sudo apt install ./PostgreSQLExplainPlanStudio-<version>-linux-x64.deb
```

Optional glibc check (should be ≤ 2.31):

```bash
objdump -T target/jpackage/PostgreSQLExplainPlanStudio/bin/PostgreSQLExplainPlanStudio \
  | grep -oE 'GLIBC_[0-9.]+' | sort -Vu
```

### Portable JAR zip (any OS + JDK 17+)

Shaded JAR that runs anywhere Java 17+ is installed (Windows, Linux, macOS -- Intel or Apple Silicon). Build on Windows (no Mac required):

```powershell
.\scripts\pack-jar.ps1
```

Unzip `target/PostgreSQLExplainPlanStudio-<version>-jar.zip`, then:

```bash
java -jar postgresql-explain-plan-studio-<version>.jar
```

Helpers in the zip: `peps-win.bat`, `chmod +x peps-linux.sh && ./peps-linux.sh`,
`chmod +x peps-mac.sh && ./peps-mac.sh` (legacy `peps.sh` still works on Unix/macOS).

### macOS -- `.app` / `.dmg` (bundled JRE)

Must be built **on a Mac** with JDK 17+ (`jpackage`). Prefer a **local** checkout (for example `~/peps`), not a network/HGFS share.

```bash
chmod +x scripts/pack-mac-app.sh
./scripts/pack-mac-app.sh
```

Outputs:

- `target/jpackage-mac/PostgreSQL Explain Plan Studio.app`
- `target/PostgreSQLExplainPlanStudio-<version>-mac-x64.zip` (or `mac-arm64`) -- unzip and drag the `.app` to Applications
- matching `.dmg` (hdiutil + Applications symlink; works over SSH, no Xcode CLT)

Unsigned builds may need right-click → Open the first time. If macOS says the app is **damaged**, clear quarantine after installing to Applications:

```bash
xattr -dr com.apple.quarantine "/Applications/PostgreSQL Explain Plan Studio.app"
```

Signing/notarization is still deferred.

## Maintainers: publishing a GitHub release

`scripts/dev-release.ps1` bumps version when needed, builds Windows + Linux + macOS assets (Linux/macOS steps SSH to your release VMs), tags, and uploads a GitHub release.

```powershell
.\scripts\dev-release.ps1
```

Interactive menu:

1. **Publish Pre-release** -- GitHub Pre-release; does **not** rewrite README Download links (Latest stays on the last Stable).
2. **Promote Pre-release (vX.Y.Z) to Stable** -- full Latest release; rewrites README Download links; then auto-bumps the working tree to the next patch version. The menu shows the current `pom.xml` version (for example `v1.1.1`).
3. **Publish to Stable** -- full Latest release; rewrites README Download links; **keeps** the working version (default prompt `1.0.0`, no bump).

**Write Reddit draft** (`-Action RedditDraft`) fills `scripts/reddit-post-template.md` with the Latest release's bullets, docs link, and macOS note, prints it, and saves it to `target/reddit/reddit-post-vX.Y.Z.md`. It never posts anything.

**Run Regression Tests & Publish Current Release** (`-Action TestAndPublishCurrent`) runs the test suite, then rebuilds and republishes the Latest Stable version named in the README download links. If the working tree is already on a later version, that working version is restored after the republish.

User docs: `docs/user` always holds the docs for the Latest Stable release. Write docs for an upcoming release in `docs/X.Y` (or `docs/X.Y.Z`). Publish Pre-release adds a "Documentation for this pre-release" link to the release notes at the release tag (README stays on the Stable docs). Promote and Publish to Stable then move that folder into `docs/user` in the release commit, repoint the release-notes link at `docs/user`, and add a Documentation link at its tag (for example `blob/v1.2.1/docs/user/README.md`) to the previous Stable release's notes. The README links only the current docs. If no such folder exists, docs are left alone.

Re-publishing the same version replaces assets but **keeps existing GitHub release notes** (only the title heading is normalized for Pre-release vs Stable). New releases still start with a title-only body; add Improvements bullets afterward with `gh release edit`, or they will survive the next promote/re-upload.

Non-interactive: `-Action PreRelease`, `-Action PromoteStable`, or `-Action Stable`, plus `-Version`, `-Yes`, and the usual `-Skip*` switches.

SSH targets and last version default from gitignored `scripts/dev-release.local.ps1` (`$PepsUbuntuSsh`, `$PepsMacSsh`, `$PepsLastVersion`), or `-UbuntuSsh` / `-MacSsh` / environment variables `PEPS_UBUNTU_SSH` / `PEPS_MAC_SSH`. Linux jpackage for published zips/`.deb` should run on **Ubuntu 20.04**.
