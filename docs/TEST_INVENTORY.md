# Test & Verification Inventory — Jenkins Fleet Stages Plugin

## Fast Pre-Docker Contract & JS Unit Suite (`scripts/verify.ps1`, < 2 sec)
1. **ES Module Syntax (`node --check --input-type=module`)** — all files in `src/main/webapp/js/*.js`.
2. **JS Unit Tests (`node --test test-js/*.test.mjs`):**
   - `test-js/subway-geometry.test.mjs` — duration formatting, `formatDownstreamLabel` (`#46`), single-branch `dy = 0`, `worstStatus`/`stageHasIssue`, `isHubExpanded`, recursive `measureStageLayout`.
   - `test-js/subway-renderer.test.mjs` — `Start`/`End` terminal nodes, XSS escaping, `UNSTABLE` yellow trunk priority over `SKIPPED`, single-branch inline `parallel`.
   - `test-js/fleet-log-helpers.test.mjs` — `stripAnsi`, `splitLineTimestamp`, `isErrorOrWarnLine`, `buildDisplayItems` (`±3` error context & repetitive noise collapsing).
   - `test-js/icon-registry.test.mjs` — 61+ icon registry entries, `ALLOWED_HINTS`, `renderRegistryGlyph` SVG output & fallback.
   - `test-js/timeline-tiles.test.mjs` — `renderTimelineSvg` and `renderTilesHtml` (downstream `displayName`, XSS escaping).
   - `test-js/fleet-app.test.mjs` — zero-dependency mock-DOM (`test-js/helpers/mock-dom.mjs`) integration tests for `fleet-app` + `fleet-controls` + `fleet-poller` + `fleet-reconcile` + `fleet-actions` + `fleet-dom` (initial fetch & `304` DOM preservation, status/tag `AND`/`!tag` filters & URL sync, view/hub/log-drawer reconciliation, CSRF `rebuild` & `Load More`, error banner & `Pause`, `HTTP 403`, `.jfs-parallel-summary` toggle).
   - `test-js/fleet-modals-tiles.test.mjs` — end-to-end mock-DOM integration tests (`#A67`) for parameterized `Rebuild` modal (`fleet-rebuild-modal.js`), `Compare` modal via card action (`fleet-compare-modal.js`), `Tiles` mode toggle & stage-click log drawer, and Bento C `RUNNING -> ABORTED` Stop transition.
   - `test-js/empty-states.test.mjs` — mock-DOM integration tests (`#A89`) for 4 contextual empty states (active filters + `hideQueued`, `FAILED=0` all-green state, job page with no builds + `Start first build` / `Configure`, and network error empty card).
   - `test-js/i18n-a11y.test.mjs` — end-to-end i18n (`#A44`), focus trap & focus return in Rebuild modal and tag popover (`#A60`), Subway roving tabindex & 2D arrow navigation (`#A61`), and viewport-aware tooltip positioning (`#A63`).
   - `test-js/batch11-features.test.mjs` — honest Gantt `startTimeMillis` timeline (`#A46`), JUnit test badges & signature (`#A52`), stage `?` description popover (`#A73`), and Compare Builds modal (`#A50`).
   - `test-js/wait-banner.test.mjs` — `collectActiveWaits`, unified `renderWaitBanner` (multi-label chips `linux`/`k8s`, collapse, jump-to-card, auto-hide), pre-stage Subway/Tiles/Timeline rendering, and `createApp()` wait→running transition (`#A93`).
3. **Contract Audits (`scripts/verify.ps1`):**
   - `.jelly` CSP & XSS audit (`escape-by-default='true'`, zero inline `<script>` without `src=`, zero `on*=`).
   - 100% i18n key parity (`Messages.properties` vs `Messages_ru.properties`).
   - Java ↔ JS icon key parity (`IconMappingRule` & `StageIconMatcher` vs `icon-registry.js`).
   - `ADR-001` dependency check (`pom.xml` has no `pipeline-graph-view`).

## Java Unit & `JenkinsRule` Integration Tests (`src/test/java/io/jenkins/plugins/fleetstages/`)
- `service/StageIconMatcherTest.java` — built-in icon keys, `sca`/`argo` hubs, precedence, custom `IconMappingRule` overrides.
- `index/GraphCacheTest.java` — deterministic `LongSupplier` clock LRU/TTL/micro-cache tests.
- `index/FleetRunIndexTest.java` — RingBuffer eviction, `FleetRunListener` updates, sorting, folder scoping, filters, `latestPerJob`, ReDoS guard, and multi-threaded `ExecutorService` concurrency stress test.
- `index/FleetScaleBenchmarkTest.java` — scalability & constant-memory benchmark (`#A69`): 100 folders × 300 `RunRef`s (45,000 inserts), parameterized query modes (`unfiltered`, `latestPerJob`, `FP+FAILED`, ReDoS-safe `regex:`, `apps:` + tags), and parallel readers/writers asserting `< 15 ms` p50/p95 latency.
- `service/StageTreeExtractorTest.java` — `JenkinsRule` pipelines, synthetic filtering, `SKIPPED`, `UNSTABLE`, caught-error `UNSTABLE`, `parallelBranches`, nested `parallel` + downstream `build job`.
- `service/StageWaitExtractorTest.java` — `StageWaitExtractor` (`#A87`, `#A93`) unit tests for `PauseAction` (`Queue`/`Executor`/`Agent`/`Node`/`Lock`, ignoring `Input`), pre-stage `RunWaitInfo`, queue `why` label parsing, `waitSinceMillis`, and innermost stage attribution.
- `config/FleetStagesConfigurationTest.java` — `FleetStagesConfiguration` (`#A76`) `parallelCollapseThreshold` validation/defaults and persistence tests.
- `service/DownstreamStageAssemblerTest.java` — `JenkinsRule` `parallel build job`, `maxDepth`, `upstreamOverflowCount`, RBAC `restricted: true`.
- `service/StageLogServiceTest.java` — `JenkinsRule` stage log tail, `segments[]`, `maxBytes` truncation, `GET api/stage-log?full=true`, RBAC.
- `service/ArgoCdServiceTest.java` — Argo CD cluster lookup, `ArgoJsonParser`, `doTestConnection`, caching, and `FLEET_ARGOCD_*` enrichment.
- `service/FailureClusterDetectorTest.java` — `normalizeError()` and `detect()` (`>= 2` failing/unstable runs, singleton filtering, downstream traversal `#A48`, >25-app `apps:` query `#A4`).
- `service/RunCompareAndMetadataTest.java` — `RunCompareService#compare` (`#A50`), `RunMetadataExtractor#extractTestSummary` (`#A52`), `StageNodeDto` `startTimeMillis` (`#A46`) and `description` (`#A73`).
- `service/TagsAndPresetsTest.java` — `FLEET_TAG_*`, `api/runs?tag=`, `q=regex:...`, and `api/presets` / `save-preset` / `delete-preset`.
- `api/FleetStagesRestApiTest.java` — `JenkinsRule` + `MockAuthorizationStrategy` folder/job RBAC, cursor pagination, `enableFailureClustering` toggle, JSON schema.
- `api/FleetSseAndI18nTest.java` — `FleetI18nService` EN/RU, `FleetEventBus` pub/sub, `sinceRev` `304 Not Modified`, `api/events` HTTP 403 RBAC.
- `api/FleetDiagnosticsApiTest.java` — `GET api/diagnostics` (`#A65`) `Jenkins.ADMINISTER` 403 vs 200 RBAC, JSON metrics (`jvm`, `graphCache`, `runIndex`, `eventBus`, `argoCd` circuit breaker, `restApi` p50/p95), Prometheus `?format=prometheus` & `Accept: text/plain`, and `FleetStagesConfiguration#getDiagnosticsSummary`.
- `action/FleetStagesJobAndActionsTest.java` — FR-15 job action, `FleetStagesRunAction`, FR-13/FR-19 `causeSummary`/`nodeName`, FR-16 `hideQueued`, FR-20 `POST api/abort` & `POST api/rebuild` / `rebuild-params` CSRF + RBAC.
- `action/FleetStagesAccessAndAppearanceTest.java` — FR-21 `FleetStagesUserProperty`, FR-24 `allowedGroups` HTTP 200 vs 403, and `j.configRoundtrip()` for `FleetStagesConfiguration`, `ArgoClusterConfig`, and `IconMappingRule`.
- `step/FleetNoteStepTest.java` — `JenkinsRule` `fleetNote` step attachment, repeated update overwrite, `StageNodeDto.toJson()`.

## Static Security & Code Quality (`pom.xml` `-Pspotbugs`, `#A70`)
- `.\build.ps1 test-compile spotbugs:check -Pspotbugs` (`make spotbugs`) — runs `spotbugs-maven-plugin` (`Max` effort, `Medium` threshold) with `findsecbugs-plugin:1.13.0` and `src/spotbugs/excludesFilter.xml`.
