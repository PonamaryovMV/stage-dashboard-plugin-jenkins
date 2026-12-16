# Test & Verification Inventory — Jenkins Fleet Stages Plugin

## Fast Pre-Docker Contract & JS Unit Suite (`scripts/verify.ps1`, < 2 sec)
1. **ES Module Syntax (`node --check --input-type=module`)** — all files in `src/main/webapp/js/*.js`.
2. **JS Unit Tests (`node --test test-js/*.test.mjs`):**
   - `test-js/subway-geometry.test.mjs` — duration formatting, `formatDownstreamLabel` (`#46`), single-branch `dy = 0`, `worstStatus`/`stageHasIssue`, `isHubExpanded`, recursive `measureStageLayout`.
   - `test-js/subway-renderer.test.mjs` — `Start`/`End` terminal nodes, XSS escaping, `UNSTABLE` yellow trunk priority over `SKIPPED`, single-branch inline `parallel`.
   - `test-js/fleet-log-helpers.test.mjs` — `stripAnsi`, `splitLineTimestamp`, `isErrorOrWarnLine`, `buildDisplayItems` (`±3` error context & repetitive noise collapsing).
   - `test-js/icon-registry.test.mjs` — 61+ icon registry entries, `ALLOWED_HINTS`, `renderRegistryGlyph` SVG output & fallback.
   - `test-js/timeline-tiles.test.mjs` — `renderTimelineSvg` and `renderTilesHtml` (downstream `displayName`, XSS escaping).
3. **Contract Audits (`scripts/verify.ps1`):**
   - `.jelly` CSP & XSS audit (`escape-by-default='true'`, zero inline `<script>` without `src=`, zero `on*=`).
   - 100% i18n key parity (`Messages.properties` vs `Messages_ru.properties`).
   - Java ↔ JS icon key parity (`IconMappingRule` & `StageIconMatcher` vs `icon-registry.js`).
   - `ADR-001` dependency check (`pom.xml` has no `pipeline-graph-view`).

## Java Unit & `JenkinsRule` Integration Tests (`src/test/java/io/jenkins/plugins/fleetstages/`)
- `service/StageIconMatcherTest.java` — built-in icon keys, `sca`/`argo` hubs, precedence, custom `IconMappingRule` overrides.
- `index/GraphCacheTest.java` — deterministic `LongSupplier` clock LRU/TTL/micro-cache tests.
- `index/FleetRunIndexTest.java` — RingBuffer eviction, `FleetRunListener` updates, sorting, folder scoping, filters, `latestPerJob`, ReDoS guard, and multi-threaded `ExecutorService` concurrency stress test.
- `service/StageTreeExtractorTest.java` — `JenkinsRule` pipelines, synthetic filtering, `SKIPPED`, `UNSTABLE`, caught-error `UNSTABLE`, `parallelBranches`, nested `parallel` + downstream `build job`.
- `service/DownstreamStageAssemblerTest.java` — `JenkinsRule` `parallel build job`, `maxDepth`, `upstreamOverflowCount`, RBAC `restricted: true`.
- `service/StageLogServiceTest.java` — `JenkinsRule` stage log tail, `segments[]`, `maxBytes` truncation, `GET api/stage-log?full=true`, RBAC.
- `service/ArgoCdServiceTest.java` — Argo CD cluster lookup, `ArgoJsonParser`, `doTestConnection`, caching, and `FLEET_ARGOCD_*` enrichment.
- `service/FailureClusterDetectorTest.java` — `normalizeError()` and `detect()` (`>= 2` failing/unstable runs, singleton filtering).
- `service/TagsAndPresetsTest.java` — `FLEET_TAG_*`, `api/runs?tag=`, `q=regex:...`, and `api/presets` / `save-preset` / `delete-preset`.
- `api/FleetStagesRestApiTest.java` — `JenkinsRule` + `MockAuthorizationStrategy` folder/job RBAC, cursor pagination, `enableFailureClustering` toggle, JSON schema.
- `api/FleetSseAndI18nTest.java` — `FleetI18nService` EN/RU, `FleetEventBus` pub/sub, `sinceRev` `304 Not Modified`, `api/events` HTTP 403 RBAC.
- `action/FleetStagesJobAndActionsTest.java` — FR-15 job action, `FleetStagesRunAction`, FR-13/FR-19 `causeSummary`/`nodeName`, FR-16 `hideQueued`, FR-20 `POST api/abort` & `POST api/rebuild` / `rebuild-params` CSRF + RBAC.
- `action/FleetStagesAccessAndAppearanceTest.java` — FR-21 `FleetStagesUserProperty`, FR-24 `allowedGroups` HTTP 200 vs 403, and `j.configRoundtrip()` for `FleetStagesConfiguration`, `ArgoClusterConfig`, and `IconMappingRule`.
- `step/FleetNoteStepTest.java` — `JenkinsRule` `fleetNote` step attachment, repeated update overwrite, `StageNodeDto.toJson()`.
