# CONTEXT.md — Jenkins Fleet Stages Plugin

## Project Goal
Autonomous Jenkins companion plugin (`jenkins-fleet-stages-plugin`, artifact `target/fleet-stages.hpi`, version `0.5.0-rc4`) that aggregates `WorkflowRun`s across nested `AbstractFolder` hierarchies (`АС -> ФП -> АПП`), `WorkflowJob`, and `WorkflowRun` pages; visualizes stages as a Subway SVG Graph (Icon Pack C + Animation #1), Gantt Timeline, or Accessible Tile View; and attaches downstream `build job` sub-pipelines inline without modifying `Jenkinsfile`s.

## Architectural Constraints & Decisions (ADR-001)
- **Stable Jenkins APIs only:** `workflow-api`, `workflow-job`, `workflow-cps`, `workflow-support`, `pipeline-graph-analysis`, `pipeline-stage-tags-metadata`, `pipeline-build-step`, `cloudbees-folder`, `credentials`, `plain-credentials`.
- **NO runtime dependency on `pipeline-graph-view`** (prevents `NoSuchMethodError` across plugin updates).
- **Build Environment:** Strictly inside Docker (`maven:3.9-eclipse-temurin-17` with persistent `/root/.m2` volume `jenkins-plugin-m2`). `build.ps1` / `Makefile` pass resilient Wagon HTTP flags with up to 3 retries. Locally `mvn` is not installed.
- **Target Jenkins Baseline:** Jenkins LTS `2.462.3` (`plugin:4.88`, `bom-2.462.x`, Java 17), compatible with Jenkins `2.580.2` Light & Dark Themes.
- **Frontend & CSP:** Vanilla ES6 Modules + inline SVG + Jenkins Design Library CSS tokens (`--button-background`, `--card-background`, `--panel-background`, etc. + `data-theme="dark"` fallbacks). Strict Jenkins CSP: zero inline `<script>` in `.jelly`, zero `on*=` attributes, config via `#jfs-root` `data-*`, CSRF Crumb on `@POST`, safe DOM/XML escaping.

## Build, Verification & Deploy Commands
- **Pre-Docker Fast Verify (< 2s):** `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1` (ES module syntax, `node --test test-js/*.test.mjs`, `.jelly` CSP, i18n parity, Java↔JS icon parity, ADR-001).
- **SpotBugs + FindSecBugs Audit:** `.\build.ps1 compile spotbugs:check -Pspotbugs` (uses `src/spotbugs/excludesFilter.xml`).
- **Targeted Java Test:** `.\build.ps1 test "-Dtest=FleetStagesRestApiTest"` (requires Docker pipe access).
- **Package `.hpi`:** `.\build.ps1 package -DskipTests` -> `target/fleet-stages.hpi`.
- **Deploy & Smoke Check:** `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\deploy-jenkins.ps1` (reads `.env.local`, uploads `.hpi`, triggers `/safeRestart`, polls until `HTTP 200` on `/job/fleet-demo/fleet-stages/api/runs`).
- **Update Knowledge Graph (0 tokens):** `uv tool run --from graphifyy python -m graphify . --update --no-viz --code-only` (or via `.git/hooks/pre-commit`).

## Performance & Security Guarantees
- Zero `Jenkins.getAllItems()` on HTTP requests: `FleetRunIndex` uses `FolderRingBuffer` (size from `maxRunsPerFolder`, default 300), `O(1)` `downstreamByUpstream` index, per-folder `folderWarmupLocks`, `RunRef`-first sorting, `latestPerJob` post-filter deduplication, and `FleetItemListener` cleanup on delete/rename/move; `QueueRunCollector` uses `BoundedCharSequence` for ReDoS-safe regex.
- Two-level `GraphCache`: 3000-entry LRU (6h TTL) for completed runs + 3s `ConcurrentHashMap` micro-cache for active runs, Single-Flight `inFlight` deduplication, `RunGraphDto#freeze()` immutability, and RBAC-scoped assembled `Downstream`/`Upstream` caching for completed runs.
- Lightweight `sinceRev` polling (`GET api/runs?sinceRev=N` -> `HTTP 304 Not Modified`, driven by `FleetQueueListener` + `FleetEventBus` even while builds are `RUNNING`, with 1s client-side duration ticker) replaces blocking `EventSource` in `fleet-app.js`; Jelly templates append `?v=${it.assetVersion}` for CSS/JS cache-busting.
- `ArgoCdService`: 500-entry LRU (scoped by credential digest) + 4-thread Async SWR + 1.5s cold-miss timeout + 30s per-cluster Circuit Breaker + parallel App-of-Apps expansion (6 threads, 4s budget, `MAX_CHILD_APPS = 20`) + SSRF URL validation, `Redirect.NEVER`, item-scoped credentials, and optional custom PEM CA (`ArgoHttpSupport` / `ArgoClusterConfig`).
- Lazy stage logs via `GET api/stage-log` (`DEFAULT_MAX_BYTES = 131_072`, `full=true` -> `2_097_152`, per-node `cursors`, no 2x `lines` duplication when `segments` are present) using reverse node scan scoped to the stage's own steps (`StageLogService`), with active silent head steps, parallel branch-local durations, `HTTP 304` live-tail (`fleet-poller.js`), two-phase virtualization, and `Wrap`/`Expand` toggles (`fleet-log.js`).
- Strict RBAC: `Item.READ` (`restricted: true` placeholder when denied), `Item.CANCEL` (`api/abort`), `Item.BUILD` (`api/rebuild*`), `Jenkins.ADMINISTER` (`GET api/diagnostics` JSON & Prometheus metrics via `FleetDiagnosticsSupport`), FR-24 `hasDashboardAccess()` (`allowAllAuthenticated` / `allowedGroups`).

## Repository Layout
- `AGENTS.md`, `BACKLOG.md`, `CHANGELOG.md`, `FEATURES.md`, `GLOSSARY.md`, `Jenkinsfile`, `TZ_ARCHITECTURE_JENKINS_FLEET_STAGES.md`
- `docs/ARCHITECTURE_DETAILS.md` — Full Stage 0–4 & RC-0.3.0 implemented feature breakdown.
- `docs/TEST_INVENTORY.md` — Complete JS & Java test suite inventory.
- `scripts/verify.ps1`, `scripts/deploy-jenkins.ps1` — Contract checks, JS tests, and Jenkins deploy/smoke scripts.
- `test-js/*.test.mjs` — Zero-dependency `node --test` unit & mock-DOM integration suite (`helpers/mock-dom.mjs`) for geometry, renderers, log helpers, icons, and frontend controller.
- `.gemini/skills/fleet-smoke-qa/SKILL.md` — Post-deploy browser & `gemini_decide` visual QA skill.
- `src/main/java/io/jenkins/plugins/fleetstages/` (`action`, `api`, `index`, `service`, `model`, `step`, `config`)
- `src/main/resources/` (`Messages*.properties`, Jelly views & help files)
- `src/main/webapp/` (`css/fleet-stages.css` importing `jfs-*.css` partials; `js/fleet-app.js` entry point composing `fleet-poller.js`, `fleet-reconcile.js`, `fleet-controls.js`, `fleet-actions.js`, `fleet-dom.js`, `fleet-log*.js`, and renderers)
- `src/test/java/io/jenkins/plugins/fleetstages/` (`action`, `api`, `index`, `service`, `step`)
- `graphify-out/` — Codebase AST knowledge graph (`graph.json`, `GRAPH_REPORT.md`).

## Current Status
- **Release Candidate `0.5.0-rc4` (`#A94`):** neutral grey `--jfs-aborted` styling (`#64748b` light / `#94a3b8` dark) across Bento C card, Log Drawer, Tiles, Timeline, and Subway SVG (stop-square badge + per-segment rail switch from green to grey at the cancellation point in both trunk and expanded nested tracks); demo pipelines in `docs/demo-pipelines/aborted-demo-pipeline.md`.
- **Release Candidate `0.5.0-rc3` (`#A92`, `#A93`):** cascade `FleetAbortSupport` (`#A92`) + unified **Executor Queue** wait banner (`fleet-wait-banner.js`), pre-stage/in-stage `StageWaitExtractor` (`PauseAction` + `Queue.Item` `why`/`getAssignedLabel`/`waitSinceMillis`), `PlaceholderTask` events in `FleetQueueListener`, and pre-stage Subway/Tiles/Timeline rendering (`#A93`).
- **Release Candidate `0.5.0-rc2` (`#A90`, `#A91`):** zoomed Subway SVG `flex-shrink: 0` (`#A90`) and log-drawer stabilization (`#A91`: `position: relative; overflow-anchor: none;`, variable-height virtualizer, preserved `.jfs-run-card` identity).
- **Release Candidate `0.5.0-rc1` & `0.4.0`:** Bento C run card (`#A82`–`#A84`), neutral `"default"` hub icon (`#A88`), Meaningful Empty States (`#A89`), Wait/Lock Badge (`#A87`), smart wide-`parallel` grouping (`#A76`), Stage Log Audit fixes (`#A56`, `#A83`–`#A86`), Run Compare (`#A50`), JUnit badges (`#A52`), honest Gantt (`#A46`), downstream clusters (`#A48`), `api/diagnostics` (`#A65`), `Jenkinsfile` (`#A66`), `SpotBugs` (`#A70`), and `FleetScaleBenchmarkTest` (`#A69`). See [CHANGELOG.md](CHANGELOG.md).
- **Remaining Backlog (`BACKLOG.md`):** `#3` (folder regex filter), `#12` (pin/star favorite jobs).
- **Details:** See [docs/ARCHITECTURE_DETAILS.md](docs/ARCHITECTURE_DETAILS.md) and [docs/TEST_INVENTORY.md](docs/TEST_INVENTORY.md).
