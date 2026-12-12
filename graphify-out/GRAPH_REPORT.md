# Graph Report - stage-dashboard-plugin-jenkins  (2026-12-13)

## Corpus Check
- 76 files · ~53,047 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 1077 nodes · 2886 edges · 50 communities (11 shown, 39 thin omitted)
- Extraction: 93% EXTRACTED · 7% INFERRED · 0% AMBIGUOUS · INFERRED: 216 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- org.junit.Test / ArgoCdServiceTest.java
- createApp() / fleet-app.js
- org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex
- subway-renderer.js / normalizeStatus()
- FailureClusterDto / FleetRunsResponse
- com.cloudbees.hudson.plugins.folder.AbstractFolder / hudson.Extension
- RunGraphDto / .toJson()
- GraphCache / GraphCache.java
- ArgoStatusDto / .fetchesAndCachesArgoStatusAndCrashLoopResourceTree()
- StageNodeSupport / StageBuilder
- FleetStagesConfiguration / .get()
- StageTreeExtractor.java / StageNodeSupport.java
- FleetStagesUserProperty.java / FleetStagesUserProperty
- FleetStagesRestApi.java / FleetRunIndex.java
- RunMetadataExtractor.java / RunMetadataExtractor
- org.jenkinsci.plugins.workflow.graph.FlowNode / .getStageLog()
- StageNodeDto / .attachRecursive()
- FleetEventBus / .i18nBundlesEventBusAndEventsEndpointRbacWork()
- DownstreamRunDto / .attachesDownstreamBuildToEnclosingStageAndMasksRestrictedChild()
- CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)
- StageLogDto / .extractsStageScopedLogsRespectsMaxBytesAndEnforcesRbac()
- .doRuns() / FleetStagesRestApi
- ArgoResourceNodeDto / .ArgoStatusDto()
- StageLogSegmentDto / .trimSegmentsToBudget()
- FleetPresetSupport / .jsonResponse()
- ArgoClusterConfig / .queryArgoCluster()
- .buildDownstreamDto() / DownstreamSupport
- TrustAllManager / java.security.cert.X509Certificate
- FleetNoteStep.java / Execution
- StageTreeExtractor / .extractStagesWithMetadata()
- SavedFilterPresetDto / org.kohsuke.stapler.DataBoundConstructor
- FleetNoteStep / org.kohsuke.stapler.DataBoundSetter
- FleetStageNoteAction / .attachesAndUpdatesStageNotesInMemoryAndJson()
- .collectQueuedRuns() / QueueRunCollector
- FleetStagesRootAction / FleetStagesRootAction.java
- FleetStagesJobAction / Override
- DownstreamStageAssembler / .resolveUpstreamCauseFallback()
- .extractsParallelBranchStages() / .extractStages()
- ArgoJsonParser / .optNonBlank()
- ArgoCdService / java.net.http.HttpClient
- ParallelBranchDto / .ParallelBranchDto()
- Override / DescriptorImpl
- Icons & Animations Lab Prototype / semanticGlyph() Prototype Renderer
- Subway Hub v4 SVG Prototype / stageCircle() Subway Prototype

## God Nodes (most connected - your core abstractions)
1. `RunGraphDto` - 90 edges
2. `StageNodeDto` - 57 edges
3. `FleetStagesConfiguration` - 41 edges
4. `createApp()` - 35 edges
5. `ArgoStatusDto` - 33 edges
6. `FleetRunIndex` - 27 edges
7. `ArgoClusterConfig` - 26 edges
8. `StageLogSegmentDto` - 26 edges
9. `normalizeStatus()` - 23 edges
10. `FleetStagesRestApi` - 23 edges

## Surprising Connections (you probably didn't know these)
- `FR-10 Argo CD Inline Tail Extension` --implemented_by--> `ArgoClusterConfig`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/config/ArgoClusterConfig.java
- `FR-10 Argo CD Inline Tail Extension` --implemented_by--> `ArgoCdService`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/service/ArgoCdService.java
- `CONTEXT.md Architecture Summary` --references--> `FleetStagesUserProperty`  [EXTRACTED]
  CONTEXT.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesUserProperty.java
- `FEATURES.md Capabilities Inventory (RU)` --references--> `FleetStagesUserProperty`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesUserProperty.java
- `FR-12 Saved Regex Filter Presets` --implemented_by--> `FleetStagesUserProperty`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesUserProperty.java

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **FR-21/24/25 Access Control, Appearance Toggle & URL Filter Sync** — src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesconfiguration_fleetstagesconfiguration, src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesuserproperty_fleetstagesuserproperty, src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi, src_main_webapp_js_fleet_app, src_main_webapp_js_fleet_actions, src_main_webapp_css_fleet_stages, src_test_java_io_jenkins_plugins_fleetstages_action_fleetstagesaccessandappearancetest_fleetstagesaccessandappearancetest [EXTRACTED 1.00]
- **FR-10 Argo CD End-to-End Flow** — src_main_java_io_jenkins_plugins_fleetstages_config_argoclusterconfig_argoclusterconfig, src_main_java_io_jenkins_plugins_fleetstages_service_argocdservice_argocdservice, src_main_java_io_jenkins_plugins_fleetstages_service_argojsonparser_argojsonparser, src_main_java_io_jenkins_plugins_fleetstages_model_argostatusdto_argostatusdto, src_main_webapp_js_subway_argo_renderargoinlinetail, src_main_webapp_js_subway_geometry_isargoexpanded, src_test_java_io_jenkins_plugins_fleetstages_service_argocdservicetest_argocdservicetest [EXTRACTED]
- **Wave 2 FR-23/FR-09/FR-12 Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi, src_main_java_io_jenkins_plugins_fleetstages_api_fleetpresetsupport_fleetpresetsupport, src_main_java_io_jenkins_plugins_fleetstages_service_failureclusterdetector_failureclusterdetector, src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesuserproperty_fleetstagesuserproperty, src_main_webapp_js_fleet_dom_renderclusterbanner, src_main_webapp_js_fleet_app_createapp_syncpresetsui, src_test_java_io_jenkins_plugins_fleetstages_service_failureclusterdetectortest_failureclusterdetectortest, src_test_java_io_jenkins_plugins_fleetstages_service_tagsandpresetstest_tagsandpresetstest [EXTRACTED]
- **Wave 3 FR-14/FR-26/FR-27/FR-28 Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_service_fleeti18nservice_fleeti18nservice, src_main_java_io_jenkins_plugins_fleetstages_index_fleeteventbus_fleeteventbus, src_main_java_io_jenkins_plugins_fleetstages_index_fleetflowgraphlistener_fleetflowgraphlistener, src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi_doevents, src_main_webapp_js_fleet_actions_createssecontroller, src_main_webapp_js_fleet_actions_applyi18ntoshell, src_main_webapp_js_timeline_renderer_rendertimelinesvg, src_test_java_io_jenkins_plugins_fleetstages_api_fleetsseandi18ntest_fleetsseandi18ntest [EXTRACTED]

## Communities (50 total, 39 thin omitted)

### Community 0 - "org.junit.Test / ArgoCdServiceTest.java"
Cohesion: 0.07
Nodes (9): FleetStagesJobAndActionsTest, FleetStagesRestApiTest, FleetRunIndexTest, ArgoCdServiceTest, DownstreamStageAssemblerTest, StageIconMatcherTest, StageLogServiceTest, TagsAndPresetsTest (+1 more)

### Community 1 - "createApp() / fleet-app.js"
Cohesion: 0.06
Nodes (65): applyI18nToShell(), applyZoom(), attachPanHandlers(), attachTooltipHandlers(), clampRunLimit(), createDrawerManager(), closeDrawer(), fetchDrawerLog() (+57 more)

### Community 2 - "org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex"
Cohesion: 0.08
Nodes (6): FleetRunIndex, FleetRunListener, FolderRingBuffer, LinkedHashMap<>, SearchMatcher, RunRef

### Community 3 - "subway-renderer.js / normalizeStatus()"
Cohesion: 0.12
Nodes (45): ALLOWED_HINTS, escapeXml(), normalizeStatus(), renderHubNode(), renderReasonPill(), renderStageNode(), sanitizeIconHint(), semanticGlyph() (+37 more)

### Community 4 - "FailureClusterDto / FleetRunsResponse"
Cohesion: 0.07
Nodes (6): FR-09 Mass Failure Clustering, FailureClusterDto, FleetRunsResponse, FailureClusterDetector, ClusterAccumulator, FailureClusterDetectorTest

### Community 5 - "com.cloudbees.hudson.plugins.folder.AbstractFolder / hudson.Extension"
Cohesion: 0.10
Nodes (4): FleetStagesFolderAction, FleetStagesFolderActionFactory, FleetStagesJobActionFactory, DescriptorImpl

### Community 7 - "GraphCache / GraphCache.java"
Cohesion: 0.13
Nodes (4): GraphCache, CacheEntry, LinkedHashMap<>, GraphCacheTest

### Community 9 - "StageNodeSupport / StageBuilder"
Cohesion: 0.14
Nodes (8): StageNodeSupport, BranchBuilder, IssueLevel, ABORTED, FAILED, NONE, UNSTABLE, StageBuilder

### Community 16 - "org.jenkinsci.plugins.workflow.graph.FlowNode / .getStageLog()"
Cohesion: 0.18
Nodes (3): StageLogSegmentSupport, StageLogService, NodeReadResult

### Community 18 - "FleetEventBus / .i18nBundlesEventBusAndEventsEndpointRbacWork()"
Cohesion: 0.15
Nodes (3): FleetEventBus, Subscription, FleetSseAndI18nTest

### Community 22 - "CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)"
Cohesion: 0.15
Nodes (15): CONTEXT.md Architecture Summary, FEATURES.md Capabilities Inventory (RU), io.jenkins.plugins:fleet-stages, README Plugin Guide & Jenkinsfile Examples (RU), Messages.properties (EN), Messages_ru.properties (RU), FR-10 Argo CD Inline Tail Extension, FR-12 Saved Regex Filter Presets (+7 more)

## Knowledge Gaps
- **9 isolated node(s):** `ABORTED`, `FAILED`, `NONE`, `UNSTABLE`, `Subway ↔ Timeline (Gantt) Prototype` (+4 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 240 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **39 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `RunGraphDto` connect `RunGraphDto / .toJson()` to `org.junit.Test / ArgoCdServiceTest.java`, `.assembleRunGraph() / .extractsDeclarativeMultiStagePipelineWithoutSyntheticStages()`, `FailureClusterDto / FleetRunsResponse`, `GraphCache / GraphCache.java`, `.collectQueuedRuns() / QueueRunCollector`, `ArgoStatusDto / .fetchesAndCachesArgoStatusAndCrashLoopResourceTree()`, `DownstreamStageAssembler.java / FleetStagesConfiguration.java`, `StageTreeExtractor.java / StageNodeSupport.java`, `FleetStagesRestApi.java / FleetRunIndex.java`, `StageNodeDto / .attachRecursive()`, `net.sf.json.JSONObject / list`, `ArgoCdService.java / ArgoClusterConfig.java`, `FleetPresetSupport / .jsonResponse()`, `.buildDownstreamDto() / DownstreamSupport`, `.extractRunGraph() / .withScopeAndPermissions()`?**
  _High betweenness centrality (0.178) - this node is a cross-community bridge._
- **What connects `ABORTED`, `FAILED`, `NONE` to the rest of the system?**
  _9 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `org.junit.Test / ArgoCdServiceTest.java` be split into smaller, more focused modules?**
  _Cohesion score 0.06788766788766788 - nodes in this community are weakly interconnected._
- **Why does `StageNodeDto` connect `StageNodeDto / .attachRecursive()` to `org.junit.Test / ArgoCdServiceTest.java`, `.assembleRunGraph() / .extractsDeclarativeMultiStagePipelineWithoutSyntheticStages()`, `org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex`, `RunGraphDto / .toJson()`, `FleetStageNoteAction / .attachesAndUpdatesStageNotesInMemoryAndJson()`, `StageNodeSupport / StageBuilder`, `DownstreamStageAssembler / .resolveUpstreamCauseFallback()`, `.extractsParallelBranchStages() / .extractStages()`, `DownstreamStageAssembler.java / FleetStagesConfiguration.java`, `StageTreeExtractor.java / StageNodeSupport.java`, `ParallelBranchDto / .ParallelBranchDto()`, `net.sf.json.JSONObject / list`, `DownstreamRunDto / .attachesDownstreamBuildToEnclosingStageAndMasksRestrictedChild()`, `.buildDownstreamDto() / DownstreamSupport`?**
  _High betweenness centrality (0.118) - this node is a cross-community bridge._
- **Should `createApp() / fleet-app.js` be split into smaller, more focused modules?**
  _Cohesion score 0.06052393857271906 - nodes in this community are weakly interconnected._
- **Why does `FR-10 Argo CD Inline Tail Extension` connect `CONTEXT.md Architecture Summary / FEATURES.md Capabilities Inventory (RU)` to `org.junit.Test / ArgoCdServiceTest.java`, `subway-renderer.js / normalizeStatus()`, `ArgoJsonParser / .optNonBlank()`, `ArgoCdService / java.net.http.HttpClient`, `ArgoClusterConfig / .queryArgoCluster()`?**
  _High betweenness centrality (0.079) - this node is a cross-community bridge._
- **Should `org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex` be split into smaller, more focused modules?**
  _Cohesion score 0.07622504537205081 - nodes in this community are weakly interconnected._