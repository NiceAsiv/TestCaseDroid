# Release guide

TestCaseDroid ships a Java CLI (thin or bundled) and a Windows x64 Electron desktop
application with its own runtime. The desktop uses the same CLI engine.

## Automated release

1. Update the numeric x.y.z version in `pom.xml`, `desktop/package.json` and `desktop/package-lock.json`.
2. Merge the change into the commit that should be released.
3. Create and push a matching annotated tag:

   ```bash
   git tag -a v1.5.0 -m "TestCaseDroid 1.5.0"
   git push origin v1.5.0
   ```

The `Release` workflow checks that tag `vX.Y.Z` matches the Maven version,
runs the full test suite, smoke-tests both CLI JARs and the AI
report exporter, generates SHA-256 checksums and a
signed GitHub artifact attestation, then creates the GitHub Release.

An existing tag can be republished from **Actions → Release → Run workflow**.
The manual input must name a tag that already exists.

## Windows installer acceptance

CI on main and tagged releases call the same [desktop workflow](.github/workflows/desktop.yml).
The Windows job builds a per-machine x64 WiX MSI from a tested staging tree.
On a disposable GitHub-hosted runner it installs a test-only 0.0.1 MSI with the same payload,
upgrades to the candidate, checks registration and shortcut, starts the installed executable
with system Java removed from its PATH, and uninstalls. This is an installer regression test,
not a historical user-data migration test. Never publish the fixture or change the UpgradeCode
for an ordinary upgrade. The release job checks the Windows checksums before assembling the
full manifest. GitHub attestation is not Windows Authenticode signing.

For branch builds, download one artifact per desired distribution. CI artifacts are not releases.

| CI artifact | Contents | Checksum file |
| --- | --- | --- |
| `desktop-windows-msi` | Installer | `SHA256SUMS-msi.txt` |
| `java-cli-all` | Bundled CLI | `SHA256SUMS-bundled.txt` |
| `java-cli-thin` | Thin CLI only; provide `lib/` separately | `SHA256SUMS-thin.txt` |

Extract the Actions artifact first. Run `sha256sum -c <checksum-file>` in the extracted
directory. The two CLI artifacts come from Ubuntu / JDK 11; all Java matrix jobs
run the offline self-check without uploading additional artifacts. Compare checksums only within the same build.

## Release assets

| Asset | Entry point | Dependencies |
| --- | --- | --- |
| `TestCaseDroid-X.Y.Z-cli-thin.jar` | CLI | External `lib/` directory |
| `TestCaseDroid-X.Y.Z-cli-all.jar` | CLI | Embedded |
| `TestCaseDroid-X.Y.Z-desktop-full-win-x64.msi` | Start menu | Electron + Java 21 runtime + engine |
| `SHA256SUMS.txt` | Verification | All release binaries |

Choose `cli-all.jar` to run with Java alone. The thin JAR excludes all dependencies.
From the matching source checkout, use
`mvn dependency:copy-dependencies "-DincludeScope=runtime" "-DoutputDirectory=target/lib"`
and place the downloaded thin JAR under `target/`:

```text
TestCaseDroid-X.Y.Z-cli-thin.jar
lib/
├── soot-*.jar
└── ...
```

Verify a checksum:

```bash
sha256sum -c SHA256SUMS.txt
```

Verify GitHub build provenance:

```bash
gh attestation verify TestCaseDroid-X.Y.Z-cli-all.jar \
  --repo NiceAsiv/TestCaseDroid
```

## Required repository settings

GitHub Actions must be enabled and workflow permissions must allow
`GITHUB_TOKEN` to create releases. The workflow declares only the permissions
needed for release uploads and artifact attestations; no repository secret is
required.
