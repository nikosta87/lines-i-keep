# Repository maintenance

## Production channel

Public contributions are welcome. The maintainer distributes beta builds privately. After approval, apply only the reviewed source changes to a fresh branch from public `main`. Keep private Git history, workflows, credentials and beta branding out of the public tree. Inspect the diff before pushing, then open a pull request and rerun the public checks. Publishing a signed release requires separate approval.

## Builds and retention

[Android quality](../../.github/workflows/android.yml) builds pull requests and pushes to main. It cancels obsolete builds on the same ref. Release verification and manual requests run separately. The workflow has read-only repository permissions and uses actions pinned to full revisions.

- The workflow never uploads APKs. Leave `release_tag` empty for a manual build or supply a published tag to verify the release assets.
- Keep the signed APK, matching SHA-256 file and corresponding source ZIP together in a [GitHub release](https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases). Preserve stable release history and checksums. There is no workflow with permission to delete releases or tags.
- Configure a short default retention for logs and future artifacts under repository Actions settings. Thirty days is a reasonable starting point. The per-artifact duration cannot exceed the repository or organization limit. See [artifact retention](https://docs.github.com/en/actions/using-workflows/storing-workflow-data-as-artifacts).
- [Dependabot](../../.github/dependabot.yml) checks Gradle dependencies and actions weekly. Review changes and test upgrades before merging. Never supply release secrets to builds triggered by pull requests.

## Source distribution

For each binary download, offer equivalent access to the matching source without an additional charge under [GPLv3 section 6(d)](../../LICENSE). Use the same release page for all three files. Include the repository, scripts, build configuration, local resources and [component source links](../licenses/runtime-sources.md). Keep these links working for as long as required. Check the upstream archives before release and mirror them with the relevant licenses if necessary. Never include a private signing key or its password.

From the clean public checkout, produce the source ZIP using `git archive --prefix=lines-i-keep/ --format=zip -o ../Lines-I-Keep-VERSION-source.zip HEAD` with the actual version. The release workflow checks all its files against the release checkout. Select the matching tag as the workflow ref when verifying a prior release manually. Apply the same source access requirements to paid downloads.

## Before publishing

1. Review the [third-party inventory](../licenses/README.md), source provenance, test fixtures and screenshots. Check the release classpath and package notices before signing. Confirm the repository URL used by the app and documentation.
2. Keep any archive of private history separate. To review a source-only copy, run `python3 tools/prepare_public.py review-name` from the project root. It uses an allowlist and refuses an existing target. Inspect the result, run a secret scan with redaction, check commit authors and verify that no credentials, backups or test APKs are present. Do not copy a working directory containing hidden build files into a release.
3. Build from the reviewed revision. Follow the [signing checks](signing.md) and [device tests](../verification.md). Keep signing material outside Git and CI artifacts.
4. Enable private vulnerability reporting, review Actions permissions, require the quality check on the main branch and enable secret scanning and push protection where available. Confirm that the release and issue links point to the intended repository before publishing a tag.
5. Check the signed download and checksum after publication. An advisory identifies any unsafe version and the version that fixes it. Review affected assets individually.
