# LoginGuard development tooling

This is a map of the tools that help contributors and agents work on LoginGuard. For setup and everyday commands, start with [Development](../README.md#development) in the README.

## What we use

| Area | Tools and purpose | When they run |
| --- | --- | --- |
| Toolchain and dependencies | `mise` and its lockfile select Java 25 and Node 26. The Maven Wrapper selects Maven. `package-lock.json` records frontend dependencies for `npm ci`. | Local setup and CI. |
| Local development | WSL Bash is the documented shell. `direnv` loads `.env` for the backend. Docker Compose runs PostgreSQL. `just` provides optional command shortcuts. `.editorconfig` guides editors and `.gitattributes` controls line endings. | When working locally. |
| Java quality | Maven compiles Java and runs the Spring context and Flyway migration tests. Spotless applies `google-java-format` in AOSP mode. `javac` reports deprecation and unchecked-operation warnings. | `spotless:apply` formats locally. Maven `verify` checks formatting and runs the tests. CI provisions a fresh PostgreSQL service. The README also documents an isolated migration check for schema changes. |
| Frontend quality | Prettier formats TypeScript and TSX. Oxlint checks code rules. `tsc` checks types and Vite builds the app. | `npm run format` formats locally. The frontend CI configuration runs `format:check`, `lint`, and `build`. |
| Local Git checks | Pre-commit checks YAML and leftover merge conflict markers. | Before each commit in a checkout that has enabled the hook. |
| GitHub automation | CI runs backend and frontend checks. A separate workflow validates Conventional Commit PR titles. Dependabot proposes weekly updates for Maven, npm, and GitHub Actions. | CI on PRs to `main` and pushes to `main`. Title validation on PR events. Dependabot on its schedule. |

Formatting keeps code style consistent. Linting flags patterns worth fixing. Type checking validates types, and tests exercise behavior. Pre-commit is a way to run tools before a local commit. GitHub branch protection is how a maintainer makes a CI check mandatory before merging.

## How agents use the repo

[AGENTS.md](../AGENTS.md) is the starting point. It tells agents which guidance to read, what to verify for each kind of change, and when to update the handoff. [CONTRIBUTING.md](../CONTRIBUTING.md) explains how to write commits and PRs. The [roadmap](ROADMAP.md) records milestones, project decisions, and the authorization contract. Research notes in `docs/experiments/` explain decisions and record verification evidence.

The repo bundles 14 skills. [The skills lockfile](../skills-lock.json) records their sources. Use them as needed for the task:

- **Plan and research:** `research`, `grilling`, `grill-with-docs`, `domain-modeling`, `to-spec`.
- **Implement, debug, and review:** `ponytail`, `tdd`, `diagnosing-bugs`, `code-review`.
- **Improve agent workflows:** `correct`, `reflect`, `create-verification-skill`, `maintain-verification-skill`, `setup-matt-pocock-skills`.

## What to add next

There is no missing tool that needs to block the next feature. The highest-value next step is to finish adopting the tools already selected. Confirm the formatter checks in hosted CI and review the [recommended GitHub merge settings](experiments/github-actions-ci.md#repository-merge-settings), especially whether the PR title check should be required on `main`.

Add behavioral checks as the app grows. When the first browser flow arrives, add a focused verification path for that flow. For protected actions, derive coverage from the roadmap’s authorization contract, including anonymous callers, owners, and other signed-in users where applicable. Add a frontend test runner when there is behavior that needs repeatable coverage and the existing backend checks and browser verification are insufficient.

Defer a dedicated Java linter, more Git hooks, commit-message enforcement, and a separate quality workflow. Add one when there is a specific recurring problem the current checks cannot catch. The [formatter research](experiments/code-formatting.md) and [pre-commit findings](experiments/pre-commit.md) explain the tools already selected.

## Security scanning and quality gates

| Tool | What it adds | When to consider it |
| --- | --- | --- |
| **Dependabot alerts and security updates** | Flags known vulnerabilities in dependencies and can open PRs for fixes. | Check whether both are enabled now. The weekly version update schedule in the repo is separate from these settings. [GitHub documentation](https://docs.github.com/en/code-security/concepts/supply-chain-security/dependabot-security-updates) |
| **CodeQL** | Analyzes Java and TypeScript source for potential vulnerabilities and errors. | Evaluate it first if LoginGuard needs source scanning before public deployment. Findings appear in GitHub code scanning. [CodeQL documentation](https://docs.github.com/en/code-security/concepts/code-scanning/codeql/codeql-code-scanning) |
| **SonarQube** | Tracks static analysis findings, duplication, test coverage, and security hotspots. A quality gate can apply thresholds to new code. | Defer until there is a reason to enforce a shared maintainability policy. Prioritize meaningful tests for the first user flows before setting a coverage threshold. [SonarQube quality gates](https://docs.sonarsource.com/sonarqube-server/2025.2/quality-standards-administration/managing-quality-gates/introduction-to-quality-gates) |
| **Snyk** | Scans dependencies, application source, container images, and infrastructure configuration. | Revisit when LoginGuard ships its own container images and Terraform, or needs one place to triage these findings. [Snyk documentation](https://docs.snyk.io/developer-tools/snyk-cli/getting-started-with-the-snyk-cli) |

Scanning and behavioral tests provide different evidence. A scanner can flag a vulnerable dependency or a suspicious code path. An authorization test can verify that one signed-in user cannot access another user’s sessions. Both kinds of evidence are useful before a public release. [Authorization contract](ROADMAP.md#authorization-contract)

## Status on 28 November 2026

The contribution guide and PR title workflow landed in [PR #11](https://github.com/jasonkwtan/loginguard/pull/11). The next tooling change adds Spotless, Prettier, targeted Java warnings, and a shared opt-in pre-commit config. Maven verification and the frontend format, lint, and build checks passed locally.
