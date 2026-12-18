# Project Agent Rules — Jenkins Fleet Stages Plugin

## Mandatory Change Tracking (Every Code Change)
After ANY code modification (feature, UI polish, bugfix, or refactor), before reporting completion to the user:
1. **Update `BACKLOG.md` and `CHANGELOG.md` (`## [Unreleased]`):**
   - If the change implements a tracked task from `BACKLOG.md`, mark it `[x]` in `BACKLOG.md` with a 1-line summary and include its ID (e.g. `(#15)`) in `CHANGELOG.md`.
   - If there was **no** prior task in `BACKLOG.md` (ad-hoc feature, UI polish, or bugfix), **always add a new item to `BACKLOG.md`** in the appropriate section with the next sequential ID, mark it `[x]` with a concise summary, and reference that ID in `CHANGELOG.md` under `## [Unreleased]` (`### Added`, `### Changed`, or `### Fixed`) so both `BACKLOG.md` and `CHANGELOG.md` stay complete and in sync.
2. **Sync project docs & Knowledge Graph (`graphify`):**
   - Update `CONTEXT.md` (keep under 8 KB; put deep stage/test history in `docs/ARCHITECTURE_DETAILS.md` and `docs/TEST_INVENTORY.md`) and `FEATURES.md` (if user-facing behavior or UI changed).
   - **Mandatory `graphify` update:** After modifying code or docs, ALWAYS update `graphify-out/graph.json` in local AST mode (0 LLM tokens, no API key needed). `scripts\verify.ps1` runs this automatically (`[7/7]`); standalone command on Windows: `& "$(uv tool dir)\graphifyy\Scripts\python.exe" -m graphify . --update --no-viz --code-only`.
3. **Verify, build, and deploy (unless the user asked to investigate only):**
   - **Fast contract & JS verification:** Always run `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1` (checks ES module syntax, `node --test test-js/*.test.mjs`, `.jelly` CSP, i18n parity, Java↔JS icon parity, and `ADR-001`).
   - **Java tests:** For Java edits, run targeted tests via `.\build.ps1 test "-Dtest=<TestClass>"`.
   - **Package & Deploy:** Package `target/fleet-stages.hpi` (`.\build.ps1 package -DskipTests`) and deploy via `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\deploy-jenkins.ps1` (uploads `.hpi`, triggers `/safeRestart`, verifies `HTTP 200` + updated asset).
   - **Post-Deploy Visual QA (for UI/CSS/Jelly changes):** Follow `.gemini/skills/fleet-smoke-qa/SKILL.md` (`chrome-devtools` console/CSP check + `gemini_decide` screenshot check).

## GitHub Push / Release Preparation
- When preparing a commit message, PR description, or GitHub Release Notes, use `CHANGELOG.md` `## [Unreleased]` as the source of truth.
- When tagging/releasing a version, move `## [Unreleased]` items into a dated `## [<version>] - YYYY-MM-DD` section and leave a fresh empty `## [Unreleased]` block at the top.
