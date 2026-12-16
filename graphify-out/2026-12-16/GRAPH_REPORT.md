# Graph Report - stage-dashboard-plugin-jenkins  (2026-12-13)

## Corpus Check
- 83 files · ~54,992 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 1113 nodes · 3014 edges · 50 communities (17 shown, 33 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 235 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- StageLogSegmentDto / StageLogService.java
- RunGraphDto / .extractRunGraph()
- org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex
- subway-renderer.js / normalizeStatus()
- org.junit.Test / GraphCache
- StageNodeSupport / StageTreeExtractor
- FailureClusterDto / FleetRunsResponse
- DownstreamStageAssemblerTest.java / FleetStagesJobAndActionsTest.java
- .fetchesAndCachesArgoStatusAndCrashLoopResourceTree() / ArgoStatusDto
- .doRuns() / FleetStagesRestApi
- createApp() / fleet-app.js
- FleetEventBus / .i18nBundlesEventBusAndEventsEndpointRbacWork()
- FleetStagesUserProperty / SavedFilterPresetDto
- RunMetadataExtractor.java / RunMetadataExtractor
- FleetStagesConfiguration / .userAppearancePropertyAndGlobalGroupAccessAreEnforced()
- StageNodeDto / .attachRecursive()
- fleet-log-helpers.js / fleet-log.js
- DownstreamRunDto / .attachesDownstreamBuildToEnclosingStageAndMasksRestrictedChild()
- FleetNoteStep.java / FleetNoteStep
- ArgoAppTreeMerger / io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto
- CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)
- org.jenkinsci.plugins.workflow.job.WorkflowJob / FleetStagesJobAction
- FleetStageNoteAction / .attachesAndUpdatesStageNotesInMemoryAndJson()
- Override / TrustAllManager
- .get() / FleetStagesRootAction
- ArgoClusterConfig.java / DescriptorImpl
- ArgoClusterConfig / .trimOrEmpty()
- .buildDownstreamDto() / DownstreamSupport
- fleet-dom.js / buildRunCardElement()
- com.cloudbees.hudson.plugins.folder.AbstractFolder / FleetStagesFolderAction
- .queryArgoCluster() / .fetchStatus()
- ArgoResourceNodeDto / .ArgoStatusDto()
- FR-10 Argo CD App-of-Apps & Inline Insert / ArgoHttpSupport
- hudson.Extension / edu.umd.cs.findbugs.annotations.NonNull
- ArgoJsonParser / .parseResourceTree()
- README Plugin Guide & Jenkinsfile Examples (RU) / ADR-001 Stable Jenkins API Stack
- DownstreamStageAssembler / .resolveUpstreamCauseFallback()
- .extractsParallelBranchStages() / .extractStages()
- FR-14 UI & REST Localization (EN/RU) / FleetI18nService
- ParallelBranchDto / .ParallelBranchDto()
- createDrawerManager() / openInspector()
- Icons & Animations Lab Prototype / semanticGlyph() Prototype Renderer
- Subway Hub v4 SVG Prototype / stageCircle() Subway Prototype

## God Nodes (most connected - your core abstractions)
1. `RunGraphDto` - 89 edges
2. `StageNodeDto` - 57 edges
3. `FleetStagesConfiguration` - 39 edges
4. `createApp()` - 35 edges
5. `FleetRunIndex` - 27 edges
6. `StageLogSegmentDto` - 26 edges
7. `ArgoStatusDto` - 24 edges
8. `FleetStagesRestApi` - 23 edges
9. `normalizeStatus()` - 23 edges
10. `StageLogDto` - 22 edges

## Surprising Connections (you probably didn't know these)
- `FR-10 Argo CD App-of-Apps & Inline Insert` --implemented_by--> `ArgoClusterConfig`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/config/ArgoClusterConfig.java
- `CONTEXT.md Architecture Summary` --references--> `FleetStagesUserProperty`  [EXTRACTED]
  CONTEXT.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesUserProperty.java
- `FEATURES.md Capabilities Inventory (RU)` --references--> `FleetStagesUserProperty`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesUserProperty.java
- `FR-12 Saved Regex Filter Presets` --implemented_by--> `FleetStagesUserProperty`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesUserProperty.java
- `README Plugin Guide & Jenkinsfile Examples (RU)` --references--> `FleetNoteStep`  [EXTRACTED]
  README.md → src/main/java/io/jenkins/plugins/fleetstages/step/FleetNoteStep.java

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **FR-21/24/25 Access Control, Appearance Toggle & URL Filter Sync** — src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesconfiguration_fleetstagesconfiguration, src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesuserproperty_fleetstagesuserproperty, src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi, src_main_webapp_js_fleet_app, src_main_webapp_js_fleet_actions, src_main_webapp_css_fleet_stages, src_test_java_io_jenkins_plugins_fleetstages_action_fleetstagesaccessandappearancetest_fleetstagesaccessandappearancetest [EXTRACTED 1.00]
- **FR-10 Argo CD End-to-End Flow** — src_main_java_io_jenkins_plugins_fleetstages_config_argoclusterconfig_argoclusterconfig, src_main_java_io_jenkins_plugins_fleetstages_service_argocdservice_argocdservice, src_main_java_io_jenkins_plugins_fleetstages_service_argojsonparser_argojsonparser, src_main_java_io_jenkins_plugins_fleetstages_model_argostatusdto_argostatusdto, src_main_webapp_js_subway_argo_renderargoinlinetail, src_main_webapp_js_subway_geometry_isargoexpanded, src_test_java_io_jenkins_plugins_fleetstages_service_argocdservicetest_argocdservicetest [EXTRACTED]
- **FR-10 Argo CD Variant A Inline Insert Flow** — src_main_java_io_jenkins_plugins_fleetstages_config_argoclusterconfig_argoclusterconfig, src_main_java_io_jenkins_plugins_fleetstages_service_argocdservice_argocdservice, src_main_java_io_jenkins_plugins_fleetstages_service_argojsonparser_argojsonparser, src_main_java_io_jenkins_plugins_fleetstages_model_rungraphdto_rungraphdto_getargostagename, src_main_webapp_js_subway_renderer_resolveargoanchorindex, src_main_webapp_js_subway_argo_renderargoinlinetail, src_main_webapp_js_subway_geometry_isargoexpanded, src_test_java_io_jenkins_plugins_fleetstages_service_argocdservicetest_argocdservicetest [EXTRACTED]
- **Wave 2 FR-23/FR-09/FR-12 Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi, src_main_java_io_jenkins_plugins_fleetstages_api_fleetpresetsupport_fleetpresetsupport, src_main_java_io_jenkins_plugins_fleetstages_service_failureclusterdetector_failureclusterdetector, src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesuserproperty_fleetstagesuserproperty, src_main_webapp_js_fleet_dom_renderclusterbanner, src_main_webapp_js_fleet_app_createapp_syncpresetsui, src_test_java_io_jenkins_plugins_fleetstages_service_failureclusterdetectortest_failureclusterdetectortest, src_test_java_io_jenkins_plugins_fleetstages_service_tagsandpresetstest_tagsandpresetstest [EXTRACTED]
- **Wave 3 FR-14/FR-26/FR-27/FR-28 Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_service_fleeti18nservice_fleeti18nservice, src_main_java_io_jenkins_plugins_fleetstages_index_fleeteventbus_fleeteventbus, src_main_java_io_jenkins_plugins_fleetstages_index_fleetflowgraphlistener_fleetflowgraphlistener, src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi_doevents, src_main_webapp_js_fleet_actions_createssecontroller, src_main_webapp_js_fleet_actions_applyi18ntoshell, src_main_webapp_js_timeline_renderer_rendertimelinesvg, src_test_java_io_jenkins_plugins_fleetstages_api_fleetsseandi18ntest_fleetsseandi18ntest [EXTRACTED]
- **FR-10 Argo CD App-of-Apps & Multi-App Flow** — src_main_java_io_jenkins_plugins_fleetstages_service_argocdservice_argocdservice, src_main_java_io_jenkins_plugins_fleetstages_service_argoapptreemerger_argoapptreemerger, src_main_java_io_jenkins_plugins_fleetstages_service_argohttpsupport_argohttpsupport, src_main_java_io_jenkins_plugins_fleetstages_service_argojsonparser_argojsonparser, src_main_webapp_js_subway_argo_renderargoinlinetail, src_test_java_io_jenkins_plugins_fleetstages_service_argocdservicetest_argocdservicetest [EXTRACTED]

## Communities (50 total, 33 thin omitted)

### Community 0 - "StageLogSegmentDto / StageLogService.java"
Cohesion: 0.06
Nodes (6): StageLogDto, StageLogSegmentDto, StageLogSegmentSupport, TrimResult, StageLogService, NodeReadResult

### Community 2 - "org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex"
Cohesion: 0.07
Nodes (7): FleetRunIndex, FleetRunListener, FolderRingBuffer, LinkedHashMap<>, SearchMatcher, RunRef, FleetRunIndexTest

### Community 3 - "subway-renderer.js / normalizeStatus()"
Cohesion: 0.12
Nodes (46): ALLOWED_HINTS, escapeXml(), normalizeStatus(), renderHubNode(), renderReasonPill(), renderStageNode(), sanitizeIconHint(), semanticGlyph() (+38 more)

### Community 4 - "org.junit.Test / GraphCache"
Cohesion: 0.08
Nodes (7): GraphCache, CacheEntry, LinkedHashMap<>, StageIconMatcher, FleetStagesRestApiTest, GraphCacheTest, StageIconMatcherTest

### Community 6 - "StageNodeSupport / StageTreeExtractor"
Cohesion: 0.09
Nodes (10): StageNodeSupport, BranchBuilder, IssueLevel, ABORTED, FAILED, NONE, UNSTABLE, StageBuilder (+2 more)

### Community 7 - "FailureClusterDto / FleetRunsResponse"
Cohesion: 0.07
Nodes (5): FailureClusterDto, FleetRunsResponse, FailureClusterDetector, ClusterAccumulator, FailureClusterDetectorTest

### Community 8 - "DownstreamStageAssemblerTest.java / FleetStagesJobAndActionsTest.java"
Cohesion: 0.18
Nodes (3): DownstreamStageAssemblerTest, StageLogServiceTest, FleetNoteStepTest

### Community 11 - "createApp() / fleet-app.js"
Cohesion: 0.16
Nodes (26): applyI18nToShell(), applyZoom(), attachPanHandlers(), attachTooltipHandlers(), clampRunLimit(), fetchPresets(), getJenkinsCrumb(), nextZoomStep() (+18 more)

### Community 12 - "FleetEventBus / .i18nBundlesEventBusAndEventsEndpointRbacWork()"
Cohesion: 0.11
Nodes (5): FleetEventBus, Subscription, FleetFlowGraphListener, FleetStagesJobAndActionsTest, FleetSseAndI18nTest

### Community 13 - "FleetStagesUserProperty / SavedFilterPresetDto"
Cohesion: 0.11
Nodes (3): FleetStagesUserProperty, DescriptorImpl, SavedFilterPresetDto

### Community 17 - "fleet-log-helpers.js / fleet-log.js"
Cohesion: 0.21
Nodes (20): createLogDrawer(), appendDisplayItems(), renderBody(), updateMatchUi(), appendLinkedAndMarked(), appendMarkedText(), appendRichText(), buildDisplayItems() (+12 more)

### Community 23 - "CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)"
Cohesion: 0.19
Nodes (15): CONTEXT.md Architecture Summary, FEATURES.md Capabilities Inventory (RU), Screenshot: Per-Build Timeline Gantt, FR-09 Mass Failure Clustering, FR-12 Saved Regex Filter Presets, FR-23 FLEET_TAG_* Tags & Regex Search, FR-26 Per-Build Subway/Timeline Gantt Toggle, FR-27 SSE Real-Time Event Stream (+7 more)

### Community 32 - "fleet-dom.js / buildRunCardElement()"
Cohesion: 0.26
Nodes (9): buildDashboardShell(), buildRunCardElement(), computeRunSignature(), el(), formatStartTime(), mkBtn(), safeJenkinsUrl(), stageSig() (+1 more)

### Community 37 - "FR-10 Argo CD App-of-Apps & Inline Insert / ArgoHttpSupport"
Cohesion: 0.29
Nodes (3): Screenshot: Argo CD Inline Tail, FR-10 Argo CD App-of-Apps & Inline Insert, ArgoHttpSupport

### Community 40 - "README Plugin Guide & Jenkinsfile Examples (RU) / ADR-001 Stable Jenkins API Stack"
Cohesion: 0.22
Nodes (6): Screenshot: Fleet Stages Dashboard, Screenshot: Pipeline Job View, Screenshot: Inline Stage Log Drawer, io.jenkins.plugins:fleet-stages, README Plugin Guide & Jenkinsfile Examples (RU), Subway ↔ Timeline (Gantt) Prototype

### Community 44 - "FR-14 UI & REST Localization (EN/RU) / FleetI18nService"
Cohesion: 0.38
Nodes (4): Messages.properties (EN), Messages_ru.properties (RU), FR-14 UI & REST Localization (EN/RU), FleetI18nService

### Community 47 - "createDrawerManager() / openInspector()"
Cohesion: 0.70
Nodes (5): createDrawerManager(), closeDrawer(), fetchDrawerLog(), liveTail(), openInspector()

## Knowledge Gaps
- **14 isolated node(s):** `ABORTED`, `FAILED`, `NONE`, `UNSTABLE`, `Subway ↔ Timeline (Gantt) Prototype` (+9 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 243 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **33 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `RunGraphDto` connect `RunGraphDto / .extractRunGraph()` to `com.cloudbees.hudson.plugins.folder.AbstractFolder / FleetStagesFolderAction`, `org.junit.Test / GraphCache`, `FleetStagesRestApi.java / DownstreamStageAssembler.java`, `FR-10 Argo CD App-of-Apps & Inline Insert / ArgoHttpSupport`, `FailureClusterDto / FleetRunsResponse`, `DownstreamStageAssemblerTest.java / FleetStagesJobAndActionsTest.java`, `.fetchesAndCachesArgoStatusAndCrashLoopResourceTree() / ArgoStatusDto`, `.doRuns() / FleetStagesRestApi`, `StageNodeDto / .attachRecursive()`, `StageTreeExtractor.java / StageNodeSupport.java`, `list / net.sf.json.JSONObject`?**
  _High betweenness centrality (0.163) - this node is a cross-community bridge._
- **What connects `ABORTED`, `FAILED`, `NONE` to the rest of the system?**
  _14 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `StageLogSegmentDto / StageLogService.java` be split into smaller, more focused modules?**
  _Cohesion score 0.058823529411764705 - nodes in this community are weakly interconnected._
- **Why does `FR-10 Argo CD App-of-Apps & Inline Insert` connect `FR-10 Argo CD App-of-Apps & Inline Insert / ArgoHttpSupport` to `.queryArgoCluster() / .fetchStatus()`, `subway-renderer.js / normalizeStatus()`, `ArgoJsonParser / .parseResourceTree()`, `README Plugin Guide & Jenkinsfile Examples (RU) / ADR-001 Stable Jenkins API Stack`, `.fetchesAndCachesArgoStatusAndCrashLoopResourceTree() / ArgoStatusDto`, `ArgoAppTreeMerger / io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto`, `CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)`, `ArgoClusterConfig / .trimOrEmpty()`?**
  _High betweenness centrality (0.096) - this node is a cross-community bridge._
- **Should `RunGraphDto / .extractRunGraph()` be split into smaller, more focused modules?**
  _Cohesion score 0.05547785547785548 - nodes in this community are weakly interconnected._
- **Why does `FleetStagesConfiguration` connect `FleetStagesConfiguration / .userAppearancePropertyAndGlobalGroupAccessAreEnforced()` to `com.cloudbees.hudson.plugins.folder.AbstractFolder / FleetStagesFolderAction`, `FleetStagesRestApi.java / DownstreamStageAssembler.java`, `hudson.Extension / edu.umd.cs.findbugs.annotations.NonNull`, `README Plugin Guide & Jenkinsfile Examples (RU) / ADR-001 Stable Jenkins API Stack`, `FleetStagesUserProperty.java / jenkins.model.Jenkins`, `.fetchesAndCachesArgoStatusAndCrashLoopResourceTree() / ArgoStatusDto`, `DownstreamStageAssembler / .resolveUpstreamCauseFallback()`, `DownstreamStageAssemblerTest.java / FleetStagesJobAndActionsTest.java`, `CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)`, `org.jenkinsci.plugins.workflow.job.WorkflowJob / FleetStagesJobAction`, `.get() / FleetStagesRootAction`, `ArgoClusterConfig / .trimOrEmpty()`?**
  _High betweenness centrality (0.076) - this node is a cross-community bridge._
- **Should `org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex` be split into smaller, more focused modules?**
  _Cohesion score 0.0673076923076923 - nodes in this community are weakly interconnected._