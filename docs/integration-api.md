# PinnacleAFK integration API 1.0.0

Server owners install only the normal PinnacleAFK plugin. Developers use
`com.pinnaclesmp:pinnacleafk-api:1.0.0` at compile time with Java 25 and
Paper 26.3 or newer. PinnacleAFK supplies the single runtime copy of
`com.pinnaclesmp.pinnacleafk.api.v1`. Never shade, relocate or install the API JAR.

This module defines the contract. Service registration and event publication
follow in #85, display ownership in #86 and #87, and reload handling in #88.
Do not assume the presence of the classes guarantees an active service.

## Consume the release asset

Pin an exact published [PinnacleAFK release](https://github.com/mccreeper1318/PinnacleAFK/releases)
that includes both `pinnacleafk-api-1.0.0.jar` and its `.sha256` file. The assets
become available when a release containing this module is published. Set
`pafkReleaseTag` in the consumer's `gradle.properties` to that exact tag, including
any prefix or prerelease suffix. The API version is independent of this tag.
No GitHub token, Maven credentials or expiring workflow URL is required.

Add the following to a Java consumer's `build.gradle.kts`. Keep the pinned hash
in source control. This example verifies the bytes before Gradle can compile
against them, including when reusing a cached download.

```kotlin
// Place imports above the plugins block.
import java.net.URI
import java.security.MessageDigest
import java.util.HexFormat

val apiFile = layout.buildDirectory.file("api/pinnacleafk-api-1.0.0.jar")
val releaseTag = providers.gradleProperty("pafkReleaseTag")
val expectedHash = "9ace31887dd9e659f03bfd4fa2405ee0fcf765795cc26c05b17cc613cda6f9c7"
val resolvePafk = tasks.register("resolvePafk") {
    inputs.property("tag", releaseTag)
    inputs.property("sha256", expectedHash)
    outputs.file(apiFile)
    outputs.upToDateWhen { false }
    doLast {
        val file = apiFile.get().asFile
        val url = "https://github.com/mccreeper1318/PinnacleAFK/releases/download/" +
            releaseTag.get() + "/" + file.name
        val bytes = if (file.exists()) file.readBytes() else URI(url).toURL().readBytes()
        val actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        check(actual == expectedHash) { "PinnacleAFK API checksum mismatch. Remove $file and verify the release." }
        if (!file.exists()) {
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
        }
    }
}
dependencies {
    compileOnly(files(apiFile).builtBy(resolvePafk))
}
```

Before publication, build from a pinned source commit with
`./gradlew :pinnacleafk-api:jar`. Verify the output in
`pinnacleafk-api/build/libs/` against `pinnacleafk-api/1.0.0.sha256`.
CI compares two clean builds and checks all class bytes against the lock.
Never edit a published lock to accept new bytes. Assign changed artifacts
a new API version, retain previous locks and update the workflows and consumer pin.

## Optional discovery

Only the consumer declares `softdepend: [PinnacleAFK]` in its plugin.yml.
Keep all v1 references inside a lazily loaded adapter. Check for an enabled
PinnacleAFK and compatible classes first. Handle missing classes and linkage
errors at that boundary. Run service calls, event handling, rendering and
claims on the Paper server thread. Schedule work from asynchronous callbacks.

1. Obtain `getRegistration(PinnacleAfkApi.class)` from Bukkit ServicesManager.
   Check the registration belongs to the enabled PinnacleAFK plugin, verify
   major 1 and the required minimum minor, and retain the provider UUID.
2. Subscribe before taking the immutable snapshot. Reconcile existing sessions
   once, without replaying events. Compare revisions only inside one provider.
3. Watch for late registration and removal. Discard old tokens, revisions and
   queued callbacks on provider or connection replacement. With no service,
   leave AFK to pAFK. For legacy versions yield overlapping formatting.
4. Keep gameplay read-only. AFK status never changes teams, roles, permissions,
   account links, membership or whitelist. Keep role formatting in chat.

## Transition and display rules

- Both events are synchronous and non-cancellable. Entry follows committed
  state and protection. Pause normal TAB writes and withdraw only the matching
  owned role component during entry. After all listeners return, pAFK checks
  the session and rereads the clean baseline before rendering. Never restore
  an old role snapshot. Leave follows removal, revocation and cleanup, even
  on silent exits. Render the latest eligible profile when available.
- `registerRenderer` returns before any renderer callback. Store the handle
  before explicit reconciliation. Provider-initiated late reconciliation waits
  until the next tick and rechecks registration and session. One registration
  is allowed. Registration grants no display authority.
- Acquire TAB and OVERHEAD independently per session. Check capability without
  side effects. A provisional token authorizes only synchronous apply. Record
  rollback data first. Verify actual ownership before commit or refresh.
  Only the exact issued token is valid. Revoke before idempotent withdrawal.
  On failure undo only owned changes, then use safe native fallback.
- A disabled pAFK indicator forbids both native and integrated AFK output.
  Reject acquisition and refresh, revoke existing claims and clean up owned
  output. Disabling only the consumer handoff lets enabled native indicators
  resume. Preserve foreign changes. Never edit a shared team to color a name.
- Close the registration while cleanup is available. Handle either disable
  order and repeat cleanup safely. Ignore stale provider and session callbacks.
