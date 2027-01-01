# Publishing Writ

Writ uses the Maven groupId `ovh.fahrenheit.writ`. Publishing requires access
to the verified `ovh.fahrenheit` namespace in Central Portal.

## First Writ release

1. Before merging, confirm ownership of the Central namespace and access to
   the existing release environments. Check the eight new coordinates and
   the legacy relocation coordinates at version 0.8.0. Rename the existing
   GitHub repository to `fahrenheit9/writ` and update Git remotes. Keep the
   0.7 maintenance branch and its original build. Check branch protections,
   environment restrictions, publishing credentials and Pages permissions.
2. [GitHub repository redirects](https://docs.github.com/en/repositories/creating-and-managing-repositories/renaming-a-repository)
   do not redirect project Pages. Serve [the legacy redirect](scripts/legacy-pages-redirect.js)
   from the owner site for requests under `/command-kit/`, for example on
   its custom 404 page. Test paths, query strings, anchors and old Javadoc.
   Avoid creating another repository at the old name because that would
   break repository redirects.
3. Preview 0.8.0 on main. Check the [migration guide](docs/guide/migration.md)
   and the Maven and Gradle consumer tests. Only the v0.8.0 release enables
   the eight relocation POMs at publication. The parent and seven Writ
   libraries remain the regular publication set. Examples stay local.
4. After Central serves all seven JARs, run
   `python3 api-compatibility/pin-writ.py > target/writ-baseline.json`.
   Review the artifact hashes against the release. Replace
   `api-compatibility/baseline.json` with that file in a follow-up commit
   and rerun the advisory. Until then the report shows a pending baseline.
5. For a 0.7.x patch, use the workflow from `maintenance/0.7` with its
   original group and asset names. Check that the release is archived and
   the highest semantic version still owns the stable homepage. Do not
   merge the rename into that line.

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
9. In Settings → Pages, select GitHub Actions as the source. Run Verify manually on `main`
   for the first deployment. The static site needs no paid hosting or custom domain.

## Review workflow dependencies

Dependabot checks GitHub Actions weekly. For each update, review the upstream
diff and release notes, including any nested actions and changes to permissions
or credential handling. Match the release tag to its commit in the original
repository using `git ls-remote --tags https://github.com/OWNER/REPO.git`.
Use the peeled commit for annotated tags. Keep the full commit SHA after
`@` and the exact version in a trailing comment. Local reusable workflows
under `.github/workflows/` follow the caller's commit.

Run `actionlint` and `python3 scripts/check-action-pins.py` (requires PyYAML)
from the repository root. CI checks both on Java 25. When upgrading actionlint,
update the Linux amd64 archive URL and SHA-256 together in `verify.yml` after
checking the upstream release digest.

Only the tag and branch update jobs retain checkout credentials for pushes.
Keep signing and Central credentials in their respective protected environments.
Review the environment restrictions and required approvals before a release.

## Rehearse without publishing

Run **Prepare Release** on the source branch with `dry_run=true` (default).
This checks both versions without creating a tag. To verify an existing release
tag containing this workflow at the tip of its source branch, dispatch
**Publish Maven Central** on that tag with the source branch, next snapshot
version and `dry_run=true` (default). It validates the tag and runs CI, skipping
signing, Central deployment, GitHub Release creation and branch updates.
CI still uploads test coverage reports.

Never push a tag for a rehearsal. A matching tag push triggers real publication.
A live **Prepare Release** run explicitly passes `dry_run=false` to publication.

## Snapshot publishing

1. Enable snapshot publishing for the verified namespace in the
   [Central Portal namespace settings](https://central.sonatype.org/publish/publish-portal-snapshots/).
2. Create a GitHub environment named `maven-snapshots`. Allow deployments from
   the `main` branch only. Add Central token secrets `MAVEN_CENTRAL_USERNAME`
   and `MAVEN_CENTRAL_PASSWORD`. Keep signing keys in the tag-only release environment.
3. On a push to `main`, Verify runs the Java matrix before deploying the parent and
   seven libraries. The job skips stale commits and stable versions. The release
   workflow explicitly dispatches Verify after advancing `main` to the next snapshot.
4. To retry, run Verify on `main` with **Publish the verified snapshot from main**
   checked. Inspect the deployment summary and the
   [starter metadata](https://central.sonatype.com/repository/maven-snapshots/ovh/fahrenheit/writ/writ-spring-boot-starter/maven-metadata.xml).
   Snapshots are mutable and expire. See the [consumer configuration](README.md#development-snapshots).

## Version policy

Use stable tags `vMAJOR.MINOR.PATCH`. Develop on `main`. Keep one branch per
maintained minor series, such as `maintenance/0.2`. Limit patch releases to
compatible fixes. Announce breaking changes in the changelog and increment
the major version, or the minor version during initial 0.x development.

## Prepare a release in GitHub Actions

The workflow must exist on the default branch and on the selected branch.
Repository rules must allow the built-in `GITHUB_TOKEN` to push the branch and
create the tag (`contents: write`) and start workflows (`actions: write`).
No personal token is needed. If branch rules require pull requests, use the
manual procedure below and keep the protections in place.

1. Open **Actions → Prepare Release → Run workflow** and select the source branch.
   The release must match its current snapshot. Enter the version without a leading `v`.

   | Branch | Current version | Release version | Next development version |
   | --- | --- | --- | --- |
   | `main` | `0.3.0-SNAPSHOT` | `0.3.0` | `0.4.0-SNAPSHOT` |
   | `maintenance/0.2` | `0.2.1-SNAPSHOT` | `0.2.1` | `0.2.2-SNAPSHOT` |

2. Leave **Preview and test only** checked. Review the notes in the run summary
   and the diff in the logs. The preview verifies the stable build and validates
   the next snapshot without pushing changes. Edit the Unreleased section in
   `CHANGELOG.md` before publication if needed. An empty section uses non-merge
   commit subjects since the most recent reachable stable tag, excluding release chores.
3. Run again with the same inputs and **uncheck the preview** to publish.
   After verification, the workflow pushes the stable commit and annotated tag
   atomically. Avoid merging other changes until the release finishes.
4. Follow **Publish Maven Central** from the run summary. Preparation starts this
   second workflow explicitly on the tag because of GitHub's
   [workflow trigger rules](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow).
   Approve the `maven-central` environment if prompted. Check this second run
   for the publication result.
5. After Central publication and GitHub Release creation, the workflow commits
   the next snapshot and a new Unreleased section to the selected branch.
   On `main`, the next snapshot verification also publishes the documentation and coverage report.

## Publish manually from main

1. On a release preparation branch, run `python3 scripts/set-version.py 0.3.0`.
   This updates all reactor POMs, the stable dependencies and the release links in
   the README and website. The tag retains the snapshot example from that cycle.
2. Replace the unreleased heading in CHANGELOG.md with `## 0.3.0` and review the notes.
   Run `mvn clean verify`, `python3 scripts/test_release.py` and the [documentation build and checks](CONTRIBUTING.md#documentation).
   Submit the changes for review and merge after CI passes.
3. From a clean checkout, select the reviewed merge commit and verify the notes.
   The example assumes that commit is still the tip of main.

   ```sh
   git fetch origin --tags
   git switch --detach origin/main
   python3 scripts/check-release.py v0.3.0
   ```

4. Once the checks pass, tag that commit. **Pushing the tag triggers publication.**

   ```sh
   git tag -a v0.3.0 -m "Writ 0.3.0"
   git push origin refs/tags/v0.3.0
   ```

5. The workflow checks the tag, branch ancestry, module versions and notes, then gates
   deployment on Java 21 and 25 verification. Approve the environment if prompted.
   Maven signs and publishes the parent, core, test utilities, JUnit contracts, Spring adapter, MVC transport, OpenAPI module and Boot starter with sources and
   Javadoc for all seven libraries. All examples stay out of the deployment.
6. After Central confirms publication, the workflow creates the GitHub Release.
   Only the highest stable version gets the Latest label.
7. On main, prepare the next cycle with `python3 scripts/set-version.py 0.4.0-SNAPSHOT`
   and add `## Unreleased — 0.4.0` above the previous notes. This updates the snapshot
   examples while keeping the published release in the stable examples.

## Documentation versions

Starting with 0.6.0, verification builds the guide twice from the tag for the
root and the permanent version URL. Both builds include Javadoc and local search.
The GitHub Release job attaches `writ-docs.zip` from 0.8.0 onward. Earlier
releases use `command-kit-docs.zip`. Only the extracted copies of legacy
pages are rebased to `/writ/` during site assembly. Keep the
asset unchanged. Enable immutable releases in the repository settings when available.

After publication, Verify on main assembles Pages from the development bundle
and all published stable GitHub Release assets from 0.6.0 onward. A missing or
mismatched archive stops deployment. Restore the original verified asset before
retrying Verify. Publish documentation corrections in a new patch.

- `/writ/` serves the highest semantic version, including after a backport.
- `/writ/0.6.0/` keeps that exact release and its own `javadoc/`.
- `/writ/dev/` serves main with snapshot installation instructions.
- `/writ/compatibility/` serves the optional main API advisory or an unavailable notice.
- `/writ/coverage/` always serves the Java 25 report from main.

Before the first archive, the root also serves the development guide. A stable
preparation commit on main defers Pages publication until the next snapshot.
For a manual tag push, complete the snapshot update above. A maintenance release
refreshes Pages without publishing a new main snapshot.

Check `versions.json`, switch editions from a deep link and verify local search
after deployment. See the [local rehearsal](CONTRIBUTING.md#documentation).

## Backport while main advances

Create the maintenance branch once from the latest published tag in its series.

```sh
git fetch origin --tags
git switch -c maintenance/0.2 v0.2.0
git push -u origin maintenance/0.2
git switch -c fix/0.2-replay
python3 scripts/prepare-release.py advance maintenance/0.2 0.2.0 0.2.1-SNAPSHOT
```

Cherry-pick the relevant fix with `git cherry-pick -x <commit>` or implement it
with a regression test. Review the change against `maintenance/0.2`. Forward-port
any applicable fix to main separately. After merging the fix, run **Prepare Release**
on `maintenance/0.2` with the versions in the table above. Reuse the branch for subsequent patches.

## Recovery

If the tag was pushed but dispatch failed, check for an existing publication run
for that tag. If none started, rerun only the failed dispatch job.

Inspect Central Portal before retrying a failed or timed-out deployment. Published
versions are immutable. If Central succeeded and GitHub failed, rerun only the
failed GitHub job. If the artifact needs a correction, publish a new patch.

If the branch moved after publication, apply the snapshot update on a new branch
from its latest commit and submit a pull request. For example, run
`python3 scripts/prepare-release.py advance main 0.3.0 0.4.0-SNAPSHOT`
if the reactor still has version `0.3.0`. Keep the published tag unchanged.

See [Central requirements](https://central.sonatype.org/publish/requirements/)
and the [publishing plugin](https://central.sonatype.org/publish/publish-portal-maven/).
