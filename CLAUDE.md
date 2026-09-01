# Instructions for Agents

Read this file first. It contains rules for the complete repository.

## Prime Directives

* Use ASD-STE100 Simplified Technical English, Issue 9 (January 2025), including its controlled dictionary, for all new
  or changed documentation in this repository. This scope includes the docs and website.
* Keep comments terse and condensed
* Use canonical product, API, user-interface, and configuration terms as technical terms. For blcks terms, use the
  canonical vocabulary in [doc/GLOSSARY.md](doc/GLOSSARY.md). Do not change code, commands, literal names, or
  quotations.
* The nearest applicable AGENTS.md controls path-specific guidance. Root rules still apply when nested guidance is more
  specific.
* Add code documentation for public APIs and important fields, functions, types, invariants, and lifecycle behavior.
  Future maintainers must not have to infer this information from call sites.
* Keep tests and documentation up to date when changing behavior.
* Run verification that can find regressions in the changed area.
* Never claim full verification when only a partial signal was run.
* Never log PII: no raw login names, display names, email addresses, submitted auth identifiers, OAuth/OIDC provider
  subjects, tokens, passwords, auth codes, reset links, raw IPs, or full query strings.

## Tooling

* Tooling (JDK, Node, …) comes from [mise](https://mise.jdx.dev/); run `eval "$(mise activate zsh)"` before building.
  Start/stop the local stack with `mise env:local:clean-start` / `mise env:local:clean`, not `docker compose`.
* Deployed environments are `mise env:dev:create` / `mise env:prod:create` - terraform, then the ansible playbook.
  Prerequisites and follow-up: [environments/README.md](environments/README.md).
* Generative tasks like code generation or docker image builds must not be part of the `compileKotlin`, `assemble`,
  `build` or `check` chain to avoid slow build. Those tasks are always explicitly from `mise`.

## Additional Agent Rules & Context

* README.md - general project overview.
* .agents/skills/** - discoverable workflow skills. Skills prefixed authling- are Authling-specific; existing generic and chatto- skills are Chatto-specific unless their text explicitly says otherwise.
* doc/fdr/INDEX.md - blcks features behavior and rationale.
* doc/adr/INDEX.md — blcks and explicitly repository-wide architecture decisions.
* doc/architecture/INDEX.md - current blcks runtime inventory, split by components
* doc/GLOSSARY.md - canonical blcks terminology.

## Issues, Commits, And PRs

- Use Conventional Commit format for commits and PR titles, for example `fix(api): ...` or `feat(frontend)!: ...`. Only mark breaking changes when they really are breaking.
- Always create pull requests as full, ready-for-review PRs. Create a draft PR only when the user explicitly asks for a draft.
- PR bodies should use clean Markup and summarize changes and link relevant FDRs, ADRs, glossary terms, and issues.
- If a PR closes an issue, include a GitHub closing keyword such as `Closes #123.` in the body.
