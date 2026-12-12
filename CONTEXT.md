# CONTEXT.md — Jenkins Fleet Stages Plugin

## Project Goal
Autonomous Jenkins companion plugin (`jenkins-fleet-stages-plugin`, artifact `target/fleet-stages.hpi`) that aggregates pipeline runs (`WorkflowRun`) across nested `AbstractFolder` hierarchies (`АС -> ФП -> АПП`) and individual `WorkflowJob` pages, visualizes stages as a Subway SVG Graph (Icon Pack C + Animation #1), and attaches downstream `build job` sub-pipelines as focused Sub-Deck metro bunkers (`A 22 22` arcs) without modifying existing `Jenkinsfile`s.

## Architectural Constraints & Decisions (ADR-001)
- **Stable Jenkins APIs only:** `workflow-api`, `workflow-job`, `workflow-cps`, `workflow-support`, `pipeline-graph-analysis`, `pipeline-stage-tags-metadata`, `pipeline-build-step`, `cloudbees-folder`.
- **NO runtime dependency on `pipeline-graph-view`** (prevents `NoSuchMethodError` across plugin updates).
- **Build Environment:** Strictly inside Docker (`maven:3.9-eclipse-temurin-17` with persistent `/root/.m2` volume `jenkins-plugin-m2`). `build.ps1` and `Makefile` pass resilient Maven Wagon HTTP flags (`-Dmaven.resolver.transport=wagon`, `retryHandler.count=5`, `ttlSeconds=25`) with up to 3 automatic retries on dependency download errors in `build.ps1`.
- **Target Jenkins Baseline:** Jenkins LTS `2.462.3` (`org.jenkins-ci.plugins:plugin:4.88`, `io.jenkins.tools.bom:bom-2.462.x:3387.v0f2773fa_3200`, Java 17), compatible with Jenkins `2.580.2` Light & Dark Themes.
- **Downstream & Icon Patterns:** `SCA`, `Argo Deploy`, configurable `downstreamStagePatterns`, plus `enableJobPageView` and `customIconMappings` (`regex=iconKey`) in `FleetStagesConfiguration`.
- **Frontend & CSP:** Vanilla ES6 Modules + inline SVG + Jenkins Design Library CSS tokens (`--button-background`, `--card-background`, `--panel-background`, `--background`, `--input-background`, `--text-color`, etc. + `data-theme="dark"` / `prefers-color-scheme: dark` fallbacks). Strict Jenkins CSP compliance: zero inline `<script>` tags in `.jelly`, zero inline `onclick=`/`onmouseenter=` attributes, config passed via `#jfs-root` `data-*` attributes, Jenkins CSRF Crumb on `@POST` actions, and safe DOM/XML escaping.

## Performance & Security Guarantees
- Zero `Jenkins.getAllItems()` on HTTP requests: `FleetRunIndex` uses thread-safe `FolderRingBuffer` (300 runs per root folder) updated in `O(1)` by `FleetRunListener`, with non-blocking async warmup (`ensureWarmedUpAsync()`) and deterministic `warmupSync()`/`warmupFromFolder()`. Queued items are collected via `QueueRunCollector` (`Jenkins.get().getQueue().getItems()`).
- Two-level `GraphCache`: synchronized LRU cache (500 entries, 6h TTL) for completed builds + `ConcurrentHashMap` 3s micro-cache for active builds.
- No console log file reads in `GET api/runs`; `errorSummary` extracted strictly from scoped `ErrorAction`/`WarningAction` (max 120 chars, newline-stripped). Lazy stage log tail via `GET api/stage-log` (`StageLogService`, default `32_768` bytes).
- Strict RBAC: `Item.READ` on folders, jobs, downstream jobs (`restricted: true` placeholder when denied), `api/runs`, and `api/stage-log`; `Item.CANCEL` on `POST api/abort`; `Item.BUILD` on `POST api/rebuild`.

## Roadmap Status & Implemented Architecture
- **Stage 0 (Init & Docker Build):** Complete — `pom.xml` (ADR-001), resilient `build.ps1` / `Makefile`, `FleetStagesConfiguration` (`GlobalConfiguration` + `config.jelly`), `src/main/resources/index.jelly`.
- **Stage 1 (MVP):** Complete — `DownstreamRunDto`, `StageNodeDto`, `RunGraphDto`, `FleetRunsResponse`, `FleetRunIndex`, `FolderRingBuffer`, `RunRef`, `GraphCache`, `FleetRunListener`, `StageIconMatcher`, `StageTreeExtractor`, `StageNodeSupport`, `FleetStagesFolderAction`, `FleetStagesFolderActionFactory`, `FleetStagesRootAction`, `FleetStagesRestApi#doRuns`.
- **Stage 2 (Downstream `build job` & Parallel Metro Arcs):** Complete — `ParallelBranchDto`, `DownstreamStageAssembler`, `DownstreamSupport` (`DownstreamBuildAction` + `Cause.UpstreamCause` fallback, `DEFAULT_MAX_DEPTH=2` / `HARD_MAX_DEPTH=3`, `MAX_DOWNSTREAM_PER_STAGE=10` + `overflowCount`), Variant 1 symmetric diamond fork (`parallelBranches`) + Variant 3 Option C dedicated local Sub-Deck bunker (`subway-geometry.js`, `subway-renderer.js`).
- **Stage 3 (Diagnostics & Lazy Stage Logs):** Complete — `StageLogDto`, `StageLogService` (`DEFAULT_MAX_BYTES=32_768`), `FleetStagesRestApi#doStageLog`, log inspector with `[Log truncated]`.
- **Stage 3.5 (FR-11, FR-13, FR-15..20 & Dark Theme Polish):** Implemented:
  - **FR-11 (`StageIconMatcher`, `FleetStagesConfiguration`, `icon-pack-c.js`):** 16 built-in icon keys (`git`, `helm`, `argo`, `docker`, `build`, `db`, `artifact`, `vault`, `terraform`, `shield`, `test`, `notify`, `approve`, `perf`, `cleanup`, `default` + `sca` hub) + custom `regex=iconKey` overrides.
  - **FR-13 & FR-19 (`RunMetadataExtractor`, `StageTreeExtractor`, `RunGraphDto`, `StageNodeDto`):** `nodeName` (`WorkspaceAction.getNode()`), `causeSummary`, `gitBranch` & `gitCommitShort` (reflection on `BuildData` + env fallback, zero hard `git` plugin dependency).
  - **FR-15 (`FleetStagesJobAction`, `FleetStagesJobActionFactory`, `FleetStagesJobAction/{index.jelly, jobMain.jelly}`):** Job-level sidebar action & compact `jobMain.jelly` view toggled by `enableJobPageView` and `Item.READ`.
  - **FR-16 (`QueueRunCollector`, `FleetRunIndex#getQueuedRuns`):** Queued `WorkflowJob` items surfaced as `status: "QUEUED"` with `queueId`, `queueWhy`, and top sorting (`QUEUED` -> `RUNNING` -> newest).
  - **FR-17 & FR-18 (`fleet-app.js`, `fleet-dom.js`, `fleet-actions.js`, `fleet-stages.css`):** Global `Expand All` / `Collapse All` / `Only Failed` hub toggles, `Zoom -` / `100%` / `Zoom +` / `Fit` + drag-to-pan, and Dark Theme toolbar button styling (`--jfs-btn-bg`/`--jfs-btn-fg`/`--jfs-btn-border`).
  - **FR-20 (`FleetStagesRestApi#doAbort`, `#doRebuild`, `fleet-actions.js`):** `@POST api/abort` (`Item.CANCEL`) and `@POST api/rebuild` (`Item.BUILD`, preserving `ParametersAction`) with Jenkins CSRF Crumb.
  - **FR-21 (`FleetNoteStep`, `FleetStageNoteAction`, `StageNodeDto`, `subway-renderer.js`):** Pipeline step `fleetNote(text, title, tone)` attaches `FleetStageNoteAction` directly to the enclosing stage `FlowNode` in memory (last call wins) and renders a top callout card above the stage node with adaptive vertical/horizontal spacing.
- **Test Coverage (`src/test/java/io/jenkins/plugins/fleetstages/`):**
  - `service/StageIconMatcherTest.java` — 16 built-in icon keys, `sca`/`argo` hubs, precedence, custom `regex=iconKey` overrides.
  - `index/GraphCacheTest.java` — Deterministic `LongSupplier` clock LRU/TTL/micro-cache tests.
  - `index/FleetRunIndexTest.java` — RingBuffer eviction, `FleetRunListener` updates, sorting, folder scoping, filters.
  - `service/StageTreeExtractorTest.java` — `JenkinsRule` pipelines, synthetic filtering, `SKIPPED`, `UNSTABLE`, scoped `FAILED`, `parallelBranches`.
  - `service/DownstreamStageAssemblerTest.java` — `JenkinsRule` `parallel build job`, `maxDepth`, RBAC `restricted: true`.
  - `service/StageLogServiceTest.java` — `JenkinsRule` stage log tail, `maxBytes` truncation, `GET api/stage-log` RBAC.
  - `api/FleetStagesRestApiTest.java` — `JenkinsRule` + `MockAuthorizationStrategy` folder/job RBAC & JSON schema.
  - `action/FleetStagesJobAndActionsTest.java` — `JenkinsRule` FR-15 job action visibility, FR-13/FR-19 `causeSummary`/`nodeName`, FR-16 queued runs, FR-20 `POST api/abort` & `POST api/rebuild` CSRF + RBAC.
  - `step/FleetNoteStepTest.java` — `JenkinsRule` `fleetNote` step attachment, repeated update overwrite, and `StageNodeDto.toJson()` serialization.
- **Remaining Backlog (Stage 4 / v1.5–v2.0):**
  - **FR-09:** Mass failure clustering alert banner (`(stageName + normalizedError)`).
  - Shared Library version extraction (`LibrariesAction`) & filter.
  - **FR-10:** Argo CD REST API integration (Sync/Health, K8s resource tree & pod events).

## Repository Layout
- `TZ_ARCHITECTURE_JENKINS_FLEET_STAGES.md` — Full architecture & functional specification.
- `FEATURES.md` — Living inventory of implemented plugin capabilities & Stage 4 backlog.
- `jenkins_icons_animations_lab.html`, `jenkins_subway_hub_v4.html` — Visual UI/UX prototypes (Icon Pack C, Animation #1, Subway v4 geometry).
- `build.ps1` / `Makefile` — Resilient Docker build wrappers (`mvn package`, `mvn test`, `warmup`).
- `graphify-out/` — Codebase knowledge graph (`graph.json`, `GRAPH_REPORT.md`, `graph.html`).
- `src/main/java/io/jenkins/plugins/fleetstages/` — Plugin Java sources (`action`, `api`, `index`, `service`, `model`, `step`, `config`).
- `src/main/resources/` — `index.jelly` + Jelly views (`FolderAction`, `RootAction`, `JobAction`, `config.jelly`).
- `src/main/webapp/` — CSS tokens/animations & ES6 modules (`fleet-app.js`, `fleet-dom.js`, `fleet-actions.js`, `subway-geometry.js`, `subway-renderer.js`, `icon-pack-c.js`).
- `src/test/java/io/jenkins/plugins/fleetstages/` — Unit & `JenkinsRule` integration tests (`action`, `api`, `index`, `service`).

## Current Status
- **Stage 3.5 (FR-11, FR-13, FR-15–FR-21 + Dark Theme Buttons) Verified:** `33/33` tests passing (`InjectedTest` 9, `StageIconMatcherTest` 6, `GraphCacheTest` 5, `StageTreeExtractorTest` 5, `FleetRunIndexTest` 3, `FleetStagesRestApiTest` 1, `DownstreamStageAssemblerTest` 1, `StageLogServiceTest` 1, `FleetStagesJobAndActionsTest` 1, `FleetNoteStepTest` 1), `target/fleet-stages.hpi` packaged (**118,741 bytes**, ADR-001 compliant, CSP/XSS clean).
- **Remaining Stage 4 Backlog:** `FR-09` (mass failure clustering), Shared Library version filter, `FR-10` (Argo CD Resource Tree), `FR-12` (saved regex filter presets), `FR-14` (Jenkins i18n `_ru.properties` / English).
