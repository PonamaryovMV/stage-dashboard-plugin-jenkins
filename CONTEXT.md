# CONTEXT.md — Jenkins Fleet Stages Plugin

## Project Goal
Autonomous Jenkins companion plugin (`jenkins-fleet-stages-plugin`, artifact `target/fleet-stages.hpi`, version `0.3.0-rc3`) that aggregates `WorkflowRun`s across nested `AbstractFolder` hierarchies (`АС -> ФП -> АПП`), `WorkflowJob`, and `WorkflowRun` pages; visualizes stages as a Subway SVG Graph (Icon Pack C + Animation #1), Gantt Timeline, or Accessible Tile View; and attaches downstream `build job` sub-pipelines inline without modifying `Jenkinsfile`s.

## Architectural Constraints & Decisions (ADR-001)
- **Stable Jenkins APIs only:** `workflow-api`, `workflow-job`, `workflow-cps`, `workflow-support`, `pipeline-graph-analysis`, `pipeline-stage-tags-metadata`, `pipeline-build-step`, `cloudbees-folder`, `credentials`, `plain-credentials`.
- **NO runtime dependency on `pipeline-graph-view`** (prevents `NoSuchMethodError` across plugin updates).
- **Build Environment:** Strictly inside Docker (`maven:3.9-eclipse-temurin-17` with persistent `/root/.m2` volume `jenkins-plugin-m2`). `build.ps1` / `Makefile` pass resilient Wagon HTTP flags with up to 3 retries. Locally `mvn` is not installed.
- **Target Jenkins Baseline:** Jenkins LTS `2.462.3` (`plugin:4.88`, `bom-2.462.x`, Java 17), compatible with Jenkins `2.580.2` Light & Dark Themes.
- **Frontend & CSP:** Vanilla ES6 Modules + inline SVG + Jenkins Design Library CSS tokens (`--button-background`, `--card-background`, `--panel-background`, etc. + `data-theme="dark"` fallbacks). Strict Jenkins CSP: zero inline `<script>` in `.jelly`, zero `on*=` attributes, config via `#jfs-root` `data-*`, CSRF Crumb on `@POST`, safe DOM/XML escaping.

## Build, Verification & Deploy Commands
- **Pre-Docker Fast Verify (< 2s):** `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1` (ES module syntax, `node --test test-js/*.test.mjs`, `.jelly` CSP, i18n parity, Java↔JS icon parity, ADR-001).
- **Targeted Java Test:** `.\build.ps1 test "-Dtest=FleetStagesRestApiTest"` (requires Docker pipe access).
- **Package `.hpi`:** `.\build.ps1 package -DskipTests` -> `target/fleet-stages.hpi`.
- **Deploy & Smoke Check:** `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\deploy-jenkins.ps1` (reads `.env.local`, uploads `.hpi`, triggers `/safeRestart`, polls until `HTTP 200` on `/job/fleet-demo/fleet-stages/api/runs`).
- **Update Knowledge Graph (0 tokens):** `uv tool run --from graphifyy python -m graphify . --update --no-viz --code-only` (or via `.git/hooks/pre-commit`).

## Performance & Security Guarantees
- Zero `Jenkins.getAllItems()` on HTTP requests: `FleetRunIndex` uses `FolderRingBuffer` (size from `maxRunsPerFolder`, default 300), `O(1)` `downstreamByUpstream` index, per-folder `folderWarmupLocks`, `RunRef`-first sorting, and `latestPerJob` post-filter deduplication; `QueueRunCollector` uses `BoundedCharSequence` for ReDoS-safe regex.
- Two-level `GraphCache`: 3000-entry LRU (6h TTL) for completed runs + 3s `ConcurrentHashMap` micro-cache for active runs.
- Lightweight `sinceRev` polling (`GET api/runs?sinceRev=N` -> `HTTP 304 Not Modified`) replaces blocking `EventSource` in `fleet-app.js` (while keeping `FleetEventBus` / `api/events`).
- `ArgoCdService`: 500-entry LRU + 4-thread Async SWR + 1.5s cold-miss timeout + 30s per-cluster Circuit Breaker + `MAX_CHILD_APPS = 20`.
- Lazy stage logs via `GET api/stage-log` (`DEFAULT_MAX_BYTES = 32_768`, `full=true` -> `1_048_576`) using reverse node scan (`StageLogService`).
- Strict RBAC: `Item.READ` (`restricted: true` placeholder when denied), `Item.CANCEL` (`api/abort`), `Item.BUILD` (`api/rebuild*`), FR-24 `hasDashboardAccess()` (`allowAllAuthenticated` / `allowedGroups`).

## Repository Layout
- `AGENTS.md`, `BACKLOG.md`, `CHANGELOG.md`, `FEATURES.md`, `GLOSSARY.md`, `TZ_ARCHITECTURE_JENKINS_FLEET_STAGES.md`
- `docs/ARCHITECTURE_DETAILS.md` — Full Stage 0–4 & RC-0.3.0 implemented feature breakdown.
- `docs/TEST_INVENTORY.md` — Complete JS & Java test suite inventory.
- `scripts/verify.ps1`, `scripts/deploy-jenkins.ps1` — Contract checks, JS tests, and Jenkins deploy/smoke scripts.
- `test-js/*.test.mjs` — Zero-dependency `node --test` unit suite for JS geometry, renderers, log helpers, and icons.
- `.gemini/skills/fleet-smoke-qa/SKILL.md` — Post-deploy browser & `gemini_decide` visual QA skill.
- `src/main/java/io/jenkins/plugins/fleetstages/` (`action`, `api`, `index`, `service`, `model`, `step`, `config`)
- `src/main/resources/` (`Messages*.properties`, Jelly views & help files)
- `src/main/webapp/` (`css/*.css`, `js/*.js`)
- `src/test/java/io/jenkins/plugins/fleetstages/` (`action`, `api`, `index`, `service`, `step`)
- `graphify-out/` — Codebase AST knowledge graph (`graph.json`, `GRAPH_REPORT.md`).

## Current Status
- **Stage 0–4 Complete (`0.3.0-rc3`):** All Stage 4 backlog items (`FR-09`, `FR-10`, `FR-12`, `FR-14`, `FR-23`, `FR-26`, `FR-27`, `FR-28`) + Accessible Tile View + 14 enterprise performance optimizations implemented and deployed to `http://jenkins/job/fleet-demo/`.
- **Remaining Backlog (`BACKLOG.md`):** `#3` (folder regex filter), `#12` (pin/star favorite jobs).
- **Details:** See [docs/ARCHITECTURE_DETAILS.md](docs/ARCHITECTURE_DETAILS.md) and [docs/TEST_INVENTORY.md](docs/TEST_INVENTORY.md).
