# Publishing Command Kit

Command Kit uses the Maven groupId `ovh.fahrenheit.commandkit`. Publishing requires access
to the verified `ovh.fahrenheit` namespace in Central Portal.

## One-time setup

1. Protect `main`, `maintenance/*` and release tags matching `v*`. Restrict tag creation
   to maintainers and prevent tag changes or deletion.
2. Restrict the `maven-central` environment to release tags. Review workflow changes before tagging.
3. Register at https://central.sonatype.com and request the `ovh.fahrenheit` namespace.
4. Add the verification TXT record to `fahrenheit.ovh` and verify the namespace in Central Portal.
   See https://central.sonatype.org/register/namespace/#by-dns.
5. Confirm the MIT license and copyright attribution before publishing.
6. Generate a GPG signing key and publish its public key as required by Sonatype.
7. Create a Central Portal user token. In the GitHub `maven-central` environment, add secrets:
   `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` (the token credentials),
   `GPG_PRIVATE_KEY` (ASCII-armored private key), and `GPG_PASSPHRASE`.
8. Protect that environment with required reviewers if available for your repository plan.
   Protect main and require CI. Enable private vulnerability reporting.
9. In Settings → Pages, select GitHub Actions as the source. Run Documentation manually
   for the first deployment. The static site needs no paid hosting or custom domain.

## Version policy

Use stable tags `vMAJOR.MINOR.PATCH`. Develop on `main`. Keep one branch per
maintained minor series, such as `maintenance/0.1`. Limit patch releases to
compatible fixes. Announce breaking changes in the changelog and increment
the major version, or the minor version during initial 0.x development.

## Publish from main

1. On a release preparation branch, run `python3 scripts/set-version.py 0.1.0`.
   This updates all reactor POMs and both installation examples.
2. Replace the unreleased heading in CHANGELOG.md with `## 0.1.0` and review the notes.
   Run `mvn clean verify`, `python3 scripts/test_release.py` and `python3 scripts/check-docs.py`.
   Submit the changes for review and merge after CI passes.
3. From a clean checkout, select the reviewed merge commit and verify the notes.
   The example assumes that commit is still the tip of main.

   ```sh
   git fetch origin --tags
   git switch --detach origin/main
   python3 scripts/check-release.py v0.1.0
   ```

4. Once the checks pass, tag that commit. **Pushing the tag triggers publication.**

   ```sh
   git tag -a v0.1.0 -m "Command Kit 0.1.0"
   git push origin refs/tags/v0.1.0
   ```

5. The workflow checks the tag, branch ancestry, module versions and notes, then gates
   deployment on Java 21 and 25 verification. Approve the environment if prompted.
   Maven signs and publishes the parent, core, Spring adapter and Boot starter with sources and
   Javadoc for all three libraries. All examples stay out of the deployment.
6. After Central confirms publication, the workflow creates the GitHub Release.
   Only the highest stable version gets the Latest label.
7. On main, prepare the next cycle with `python3 scripts/set-version.py 0.2.0-SNAPSHOT`
   and add `## Unreleased — 0.2.0` above the previous notes.

## Backport while main advances

Create the maintenance branch once from the latest published tag in its series.

```sh
git fetch origin --tags
git switch -c maintenance/0.1 v0.1.0
git push -u origin maintenance/0.1
git switch -c fix/0.1-replay
python3 scripts/set-version.py 0.1.1-SNAPSHOT
```

Cherry-pick the relevant fix with `git cherry-pick -x <commit>` or implement it
with a regression test. Review the change against `maintenance/0.1`. Forward-port
any applicable fix to main separately. Repeat the publication steps on that line
with `origin/maintenance/0.1`, version `0.1.1` and tag `v0.1.1`. Advance the branch
to `0.1.2-SNAPSHOT` afterwards. Reuse the branch for subsequent patches.

## Recovery

Inspect Central Portal before retrying a failed or timed-out deployment. Published
versions are immutable. If Central succeeded and GitHub failed, rerun only the
failed GitHub job. If the artifact needs a correction, publish a new patch.

See [Central requirements](https://central.sonatype.org/publish/requirements/)
and the [publishing plugin](https://central.sonatype.org/publish/publish-portal-maven/).
