# Lines I Keep development guide

For installation and everyday use, see the [user guide](using-lines-i-keep.md).

Read the [project instructions](../AGENTS.md), then use the table to find the guide for your task. Each guide links to the relevant implementation and tests.

| Task | Start here |
| --- | --- |
| Start a new AI session, resume work or switch coding assistants | [AI development guide and starter prompt](ai-workflow.md) · [Roadmap](../ROADMAP.md) |
| Components, navigation, editing with the keyboard open, large text or TalkBack | [Design and interaction](design.md) |
| ViewModel, accounts, networking, HTTP on a LAN or persistent storage | [Android architecture](architecture/android.md) |
| Moments, entries, quick entries, dates and times, timeline, calendar or search filters | [Moments and search](domain/moments.md) |
| Moving, restoring or permanently deleting device entries | [Local Trash](domain/local-trash.md) |
| Writing, formatting, drafts, media, the reader gallery or Immich | [Writing and media](features/writing-and-media.md) |
| Journals, the library, writing prompts, settings or data transfers | [Library and settings](features/library-and-settings.md) |
| Adding a language or checking translations | [Android localization](features/localization.md) |
| Licensing, original prompts, icons, fonts or third-party software | [Source and distribution notices](licenses/README.md) |
| Builds, regression tests, device testing or APKs | [Testing and building](verification.md) |
| Backups, private media, recovery and exports | [Device data](features/backups.md) |
| Optional reminders in Entries and which copies count | [Backup reminders](features/backup-reminders.md) |
| GitHub Actions, retention and public release checks | [Repository maintenance](releases/maintenance.md) |
| Release signing, certificate rotation and upgrades | [Release checks](releases/signing.md) |
| Feature gaps, upstream comparisons or previous verification results | [Roadmap](../ROADMAP.md) |

These guides describe the standalone Android diary and its optional server integration. Links to Journiv use the commit reviewed in the roadmap. When comparing against a newer upstream revision, record the commit and check for changes to the server API contract. [Upstream documentation guide](https://github.com/journiv/journiv-app/blob/c5ea6b171db2b9cc5f97c353766adea5801f43d2/frontend/docs/README.md)

## Project agent responsibilities

| Review question | Agent configuration |
| --- | --- |
| Does the change preserve user data and existing workflows? | [code_reviewer](../.codex/agents/code_reviewer.toml) |
| Is the Kotlin and Compose code clear and maintainable? | [code_quality](../.codex/agents/code_quality.toml) |
| Are the interactions, visual hierarchy and accessibility appropriate? | [ui_ux](../.codex/agents/ui_ux.toml) |
| Does the workflow survive lifecycle changes and interactions with the system? | [android_expert](../.codex/agents/android_expert.toml) |
| Which regressions can be reproduced on a device or in the release artifact? | [regression_qa](../.codex/agents/regression_qa.toml) |
