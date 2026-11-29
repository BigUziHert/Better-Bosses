# Publishing a release

Use a new version for every published JAR. Increment the patch number for a compatible fix, the minor number for new functionality and the major number for an incompatible change.

1. Set `mod_version` in `gradle.properties` and update the README's install instructions and release links. The production JAR filename and NeoForge metadata use that version.
2. Run `.\gradlew.bat clean build clientPlaytestClasses` with JDK 21, then test that JAR in the disposable server and run the checks relevant to the release. Follow the [test harness guide](../../tests/TESTING.md).
3. Record the changes and observed results in `docs/releases/<version>.md`. Save the SHA-256 of the tested JAR in `docs/releases/<version>.sha256`, using one line with the lowercase digest, two spaces and the JAR filename.
4. Push the version change, notes and checksum together to `main`. The [release workflow](../../.github/workflows/release.yml) rebuilds the mod, checks its digest, and publishes the `v<version>` tag, release notes, production JAR and checksum on GitHub. A build or checksum failure stops publication. Published versions keep their original tag and assets.

The packaged test helper belongs in the disposable runtime. The downloadable release asset is the production mod.
