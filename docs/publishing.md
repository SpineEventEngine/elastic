# Publishing & release runbook

The Phase 6 release step. It is **deliberately not automated**: publishing a
released version to Maven Central is **irreversible** (an accepted version can never
be re-uploaded or deleted) and requires **secret credentials** (a signing key and a
Central Portal token). This page is the checklist a human follows; the safe local
half can be run any time.

## What a KMP library publishes

The Kotlin Multiplatform plugin produces **one Maven publication per target plus an
umbrella**, not a single artifact:

| Publication | Coordinates (example) | Role |
|-------------|-----------------------|------|
| `kotlinMultiplatform` (root) | `io.spine:elastic:<v>` | umbrella; carries Gradle Module Metadata (`.module`) that redirects common consumers to the right per-target artifact |
| `jvm` | `io.spine:elastic-jvm:<v>` | JVM jar + POM |
| `macosArm64` | `io.spine:elastic-macosarm64:<v>` | Apple-silicon klib |
| `linuxX64`, `linuxArm64`, `mingwX64`, `iosArm64`, `iosSimulatorArm64` | `elastic-<target>` | one klib each |

Each set is the primary artifact + `-sources.jar` + `-javadoc.jar` + `.pom` (+ the
root `.module`), **each signed (`.asc`) with checksums**. The coordinate suffix is
the **lowercased** target name (`-macosarm64`, not `-macosArm64`).

**Host constraint:** the Apple-silicon klibs can only be built on **macOS**. Publish
the whole set **from one macOS host in one shot** — splitting the publication across
hosts causes Central to reject the deployment. This is why a KMP release runs on a
Mac (it can build everything a Linux runner can, plus the Apple klibs).

## Safe, local, reversible — do this any time

`publishToMavenLocal` needs **no credentials and no network**, writes only to
`~/.m2/repository`, and is fully reversible (delete the directory). It is the correct
smoke test of the publication wiring, POM contents, and artifact set.

```bash
# The version gate first: a stale version would clobber the Maven-Local artifact
# that consumer integration tests rely on. (This repo enforces it via a hook.)
./gradlew :elastic:publishToMavenLocal
ls -R ~/.m2/repository/io/spine/elastic*/   # inspect the full artifact set
```

> As of this writing the `elastic` module applies `kmp-module` but **not**
> `kmp-publish`, so it registers no publication tasks yet. Wiring publication is the
> first release task below; until then, `publishToMavenLocal` produces only the
> default KMP publications (no docs/sources jars, no signing).

## Wiring publication (one-time, in the build)

The repo already ships the Spine convention for KMP publishing — apply it on
`elastic`:

```kotlin
// elastic/build.gradle.kts
plugins {
    `kmp-module`
    `kmp-publish`          // adds maven-publish + attaches the docs jars
}

spinePublishing {
    destinations = setOf(/* the Spine remote(s), or Central — see below */)
    customPublishing = true   // required: spinePublishing delegates KMP to kmp-publish
}
```

`kmp-publish` attaches the HTML-docs jar to the `kotlinMultiplatform` and `jvm`
publications; `spinePublishing` fills in the POM (name, description, url, licenses,
developers, scm) and the destination repositories. Validate with
`publishToMavenLocal` before configuring any remote destination.

## Maven Central (Central Portal) — the irreversible step

**Prerequisites (all must hold):**

1. **A non-SNAPSHOT version.** Central rejects `-SNAPSHOT`. The project is currently
   on a `1.0.0-SNAPSHOT-NNN` line; a Central release needs a real `1.0.0`-class
   version (a separate, deliberate version decision — not this phase's snapshot bump).
2. **A claimed/verified namespace** for `io.spine` on the Central Portal
   (`central.sonatype.com` — the legacy OSSRH / `oss.sonatype.org` path reached
   end-of-life on 2025-06-30; new deployments use the Portal).
3. **A Portal token** (a generated token, *not* the login password):
   `ORG_GRADLE_PROJECT_mavenCentralUsername` / `...Password`.
4. **A PGP signing key**, published to a public keyserver, provided in memory:
   `ORG_GRADLE_PROJECT_signingInMemoryKey` (+ `...KeyPassword`, + `...KeyId` for a
   subkey). Every artifact must carry a `.asc` signature.
5. **A complete POM:** name, description, url, licenses, developers, scm — filled by
   `spinePublishing`.

**Release:**

```bash
# Build + sign all publications and stage them to the Portal. Still requires a
# manual "release" click in the Portal UI (or use the auto-release variant, which
# is one-way). Some plugin versions need --no-configuration-cache.
./gradlew publishAllPublicationsToMavenCentralRepository
```

Then verify the full artifact set (root `.module`, every per-target jar,
`-sources`/`-javadoc`, `.pom`, `.asc`, checksums) appears before releasing.

## Boundary

| Step | Class |
|------|-------|
| `publishToMavenLocal`, footprint/JMH runs, POM generation | **safe / local / reversible** |
| Wiring `kmp-publish` + `spinePublishing` in the build | safe (a build change; validate locally) |
| Signing locally (needs the private key) | local, but **touches a secret** |
| Claiming the namespace, generating a Portal token | one-time, needs Portal login |
| `publish...ToMavenCentral...` | **needs secret credentials; released versions are permanent and immutable** |

The last row is the human-gated action. Everything above it is reproducible without
secrets and is what this phase delivers and validates.
