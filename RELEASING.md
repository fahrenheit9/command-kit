# Publishing Command Kit

The repository is prepared for publishing, but no GitHub repository or Maven Central release
has been created. `dev.commandkit` is a local development groupId, not a verified namespace.

## One-time setup

1. Choose the final project name and create a public GitHub repository.
2. Set `github.owner` and `github.repository` in the root POM.
3. Register at https://central.sonatype.com and verify a namespace, such as
   `io.github.YOUR_USERNAME`. See https://central.sonatype.org/register/namespace/.
4. Replace `dev.commandkit` **only in Maven groupId elements** throughout the POMs and documentation
   dependency examples. Java package names can stay `dev.commandkit`.
5. Confirm the MIT license and copyright attribution before publishing.
6. Generate a GPG signing key and publish its public key as required by Sonatype.
7. Create a Central Portal user token. In the GitHub `maven-central` environment, add secrets:
   `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` (the token credentials),
   `GPG_PRIVATE_KEY` (ASCII-armored private key), and `GPG_PASSPHRASE`.
8. Protect that environment with required reviewers if available for your repository plan.
   Protect main and require CI. Enable private vulnerability reporting.
9. In Settings → Pages, select GitHub Actions as the source. Run Documentation manually
   for the first deployment. The static site needs no paid hosting or custom domain.

## Release

1. Update all reactor versions, including the example parent and local dependencies, using
   `mvn versions:set -DnewVersion=0.1.0 -DgenerateBackupPoms=false`.
2. Update the changelog and run `mvn clean verify` and `python3 scripts/check-docs.py`.
3. Run `python3 scripts/check-release.py v0.1.0`.
4. Commit, then create and push the matching tag `v0.1.0`.
5. The tag workflow verifies the project, attaches sources and Javadoc, signs the artifacts,
   and publishes the parent POM plus command-core and command-spring to Maven Central.
   The runnable example is excluded from publication.
6. Check publication in Central before creating a GitHub Release with the changelog.
   Then move the development version to the next SNAPSHOT.

Published Central versions are immutable. Do not rerun a completed publication for the same version.
The build uses the Central Portal plugin, not the retired OSSRH staging service.

Official requirements: https://central.sonatype.org/publish/requirements/
Plugin reference: https://central.sonatype.org/publish/publish-portal-maven/
