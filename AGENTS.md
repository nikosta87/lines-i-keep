# Contributing to Lines I Keep

These instructions apply to Lines I Keep, a standalone Android diary with an optional Journiv integration. Start with the [development guide](docs/README.md). In a new AI session, read the [AI development guide](docs/ai-workflow.md) and check the [roadmap](ROADMAP.md) against the current checkout. The latest user request sets the scope. A plan is not permission to implement or release it.

This public repository hosts production releases and welcomes contributions. The maintainer develops and tests new features in a separate private channel. Follow the [review process](docs/releases/maintenance.md#production-channel) when bringing approved changes here.

Read the page for your task, then open the Kotlin files and tests it links to. For UI changes, also read the [design guide](docs/design.md). Before editing, check the repository, branch and existing changes. Preserve unrelated work and keep historical private content out of the public tree.

Write repository documentation, code comments and default Android strings in English. Keep the German app translation in `values-de` and preserve legacy identifiers when reading existing user data.

- **App changes** start where the user starts. For example, follow the **Edit** action through saving and reopening the entry from the server. Reuse the existing Compose components, the model that owns the state, and the shared network transport.
- **Data format changes** must account for existing server entries, local drafts and offline copies. For a new server feature, check the route, response schema and filtering or write logic at the documented upstream revision. Record missing server capabilities in the roadmap. [Architecture](docs/architecture/android.md) · [Roadmap](ROADMAP.md)
- **Behavior changes** belong on the relevant feature page when they change a lasting contract. Keep usage and installation instructions in the [project overview](README.md), and record feature gaps and verification results in the [roadmap](ROADMAP.md).
- **Verification** should cover the workflow that changed. Report what ran on the JVM, which device or emulator you used, and what kind of server you tested against. The [verification guide](docs/verification.md) explains the available Gradle tasks and what each covers.

The five [project agents](.codex/agents/) review behavior and data integrity, Kotlin code quality, UI and accessibility, Android lifecycle behavior, and regressions. When reviewers share an emulator, one person or agent coordinates device interaction. A single assistant can use the same [review checklist](docs/ai-workflow.md#review-and-verification). Finish with a [handoff](docs/ai-workflow.md#finish-and-hand-off) stating what changed, what was tested and what remains.

This structure follows Journiv’s practice of documenting design, feature behavior and technical verification separately. [Upstream instructions](https://github.com/journiv/journiv-app/blob/c5ea6b171db2b9cc5f97c353766adea5801f43d2/frontend/AGENTS.md)
