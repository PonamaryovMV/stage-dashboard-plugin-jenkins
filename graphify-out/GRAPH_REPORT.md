# Graph Report - stage-dashboard-plugin-jenkins  (2026-12-13)

## Corpus Check
- 81 files · ~53,497 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 1086 nodes · 2905 edges · 33 communities (13 shown, 20 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 219 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- org.junit.Test / ArgoCdServiceTest.java
- FleetStagesRestApi.java / net.sf.json.JSONObject
- .doRuns() / FleetStagesRestApi
- createApp() / fleet-app.js
- RunGraphDto / .extractRunGraph()
- org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex
- subway-renderer.js / normalizeStatus()
- com.cloudbees.hudson.plugins.folder.AbstractFolder / hudson.Extension
- FailureClusterDto / FleetRunsResponse
- FleetNoteStep.java / FleetStageNoteAction
- StageLogSegmentDto / StageLogDto
- StageTreeExtractor.java / StageLogService.java
- ArgoStatusDto / .fetchesAndCachesArgoStatusAndCrashLoopResourceTree()
- GraphCache / GraphCache.java
- StageNodeSupport / StageBuilder
- FleetStagesConfiguration / .get()
- RunMetadataExtractor.java / RunMetadataExtractor
- StageNodeDto / .attachRecursive()
- org.jenkinsci.plugins.workflow.graph.FlowNode / .getStageLog()
- DownstreamRunDto / .attachesDownstreamBuildToEnclosingStageAndMasksRestrictedChild()
- ArgoClusterConfig / .queryArgoCluster()
- ArgoResourceNodeDto / .ArgoStatusDto()
- StageTreeExtractor / .extractStagesWithMetadata()
- TrustAllManager / java.security.cert.X509Certificate
- .buildDownstreamDto() / DownstreamSupport
- FleetStagesRootAction / FleetStagesRootAction.java
- DownstreamStageAssembler / .resolveUpstreamCauseFallback()
- .extractsParallelBranchStages() / .extractStages()
- ArgoCdService / java.net.http.HttpClient
- ParallelBranchDto / .ParallelBranchDto()
- Icons & Animations Lab Prototype / semanticGlyph() Prototype Renderer
- Subway Hub v4 SVG Prototype / stageCircle() Subway Prototype

## God Nodes (most connected - your core abstractions)
1. `RunGraphDto` - 92 edges
2. `StageNodeDto` - 57 edges
3. `FleetStagesConfiguration` - 41 edges
4. `createApp()` - 35 edges
5. `ArgoStatusDto` - 32 edges
6. `FleetRunIndex` - 27 edges
7. `StageLogSegmentDto` - 26 edges
8. `ArgoClusterConfig` - 26 edges
9. `FleetStagesRestApi` - 23 edges
10. `normalizeStatus()` - 23 edges

## Surprising Connections (you probably didn't know these)
- `FR-10 Argo CD Inline Insert (Variant A)` --implemented_by--> `ArgoCdService`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/service/ArgoCdService.java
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
- **Wave 2 FR-23/FR-09/FR-12 Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi, src_main_java_io_jenkins_plugins_fleetstages_api_fleetpresetsupport_fleetpresetsupport, src_main_java_io_jenkins_plugins_fleetstages_service_failureclusterdetector_failureclusterdetector, src_main_java_io_jenkins_plugins_fleetstages_config_fleetstagesuserproperty_fleetstagesuserproperty, src_main_webapp_js_fleet_dom_renderclusterbanner, src_main_webapp_js_fleet_app_createapp_syncpresetsui, src_test_java_io_jenkins_plugins_fleetstages_service_failureclusterdetectortest_failureclusterdetectortest, src_test_java_io_jenkins_plugins_fleetstages_service_tagsandpresetstest_tagsandpresetstest [EXTRACTED]
- **Wave 3 FR-14/FR-26/FR-27/FR-28 Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_service_fleeti18nservice_fleeti18nservice, src_main_java_io_jenkins_plugins_fleetstages_index_fleeteventbus_fleeteventbus, src_main_java_io_jenkins_plugins_fleetstages_index_fleetflowgraphlistener_fleetflowgraphlistener, src_main_java_io_jenkins_plugins_fleetstages_api_fleetstagesrestapi_fleetstagesrestapi_doevents, src_main_webapp_js_fleet_actions_createssecontroller, src_main_webapp_js_fleet_actions_applyi18ntoshell, src_main_webapp_js_timeline_renderer_rendertimelinesvg, src_test_java_io_jenkins_plugins_fleetstages_api_fleetsseandi18ntest_fleetsseandi18ntest [EXTRACTED]
- **FR-10 Argo CD Variant A Inline Insert Flow** — src_main_java_io_jenkins_plugins_fleetstages_config_argoclusterconfig_argoclusterconfig, src_main_java_io_jenkins_plugins_fleetstages_service_argocdservice_argocdservice, src_main_java_io_jenkins_plugins_fleetstages_service_argojsonparser_argojsonparser, src_main_java_io_jenkins_plugins_fleetstages_model_rungraphdto_rungraphdto_getargostagename, src_main_webapp_js_subway_renderer_resolveargoanchorindex, src_main_webapp_js_subway_argo_renderargoinlinetail, src_main_webapp_js_subway_geometry_isargoexpanded, src_test_java_io_jenkins_plugins_fleetstages_service_argocdservicetest_argocdservicetest [EXTRACTED]

## Communities (33 total, 20 thin omitted)

### Community 0 - "org.junit.Test / ArgoCdServiceTest.java"
Cohesion: 0.06
Nodes (10): StageIconMatcher, FleetStagesJobAndActionsTest, FleetStagesRestApiTest, FleetRunIndexTest, ArgoCdServiceTest, DownstreamStageAssemblerTest, StageIconMatcherTest, StageLogServiceTest (+2 more)

### Community 1 - "FleetStagesRestApi.java / net.sf.json.JSONObject"
Cohesion: 0.05
Nodes (4): FleetStagesUserProperty, DescriptorImpl, SavedFilterPresetDto, ArgoJsonParser

### Community 2 - ".doRuns() / FleetStagesRestApi"
Cohesion: 0.06
Nodes (25): CONTEXT.md Architecture Summary, FEATURES.md Capabilities Inventory (RU), Screenshot: Argo CD Inline Tail, Screenshot: Fleet Stages Dashboard, Screenshot: Pipeline Job View, Screenshot: Inline Stage Log Drawer, Screenshot: Per-Build Timeline Gantt, io.jenkins.plugins:fleet-stages (+17 more)

### Community 3 - "createApp() / fleet-app.js"
Cohesion: 0.06
Nodes (65): applyI18nToShell(), applyZoom(), attachPanHandlers(), attachTooltipHandlers(), clampRunLimit(), createDrawerManager(), closeDrawer(), fetchDrawerLog() (+57 more)

### Community 5 - "org.jenkinsci.plugins.workflow.job.WorkflowRun / FleetRunIndex"
Cohesion: 0.08
Nodes (6): FleetRunIndex, FleetRunListener, FolderRingBuffer, LinkedHashMap<>, SearchMatcher, RunRef

### Community 6 - "subway-renderer.js / normalizeStatus()"
Cohesion: 0.12
Nodes (46): ALLOWED_HINTS, escapeXml(), normalizeStatus(), renderHubNode(), renderReasonPill(), renderStageNode(), sanitizeIconHint(), semanticGlyph() (+38 more)

### Community 7 - "com.cloudbees.hudson.plugins.folder.AbstractFolder / hudson.Extension"
Cohesion: 0.08
Nodes (5): FleetStagesFolderAction, FleetStagesFolderActionFactory, FleetStagesJobAction, FleetStagesJobActionFactory, DescriptorImpl

### Community 8 - "FailureClusterDto / FleetRunsResponse"
Cohesion: 0.07
Nodes (6): FR-09 Mass Failure Clustering, FailureClusterDto, FleetRunsResponse, FailureClusterDetector, ClusterAccumulator, FailureClusterDetectorTest

### Community 9 - "FleetNoteStep.java / FleetStageNoteAction"
Cohesion: 0.08
Nodes (4): FleetStageNoteAction, FleetNoteStep, DescriptorImpl, Execution

### Community 10 - "StageLogSegmentDto / StageLogDto"
Cohesion: 0.09
Nodes (3): StageLogDto, StageLogSegmentDto, TrimResult

### Community 13 - "GraphCache / GraphCache.java"
Cohesion: 0.13
Nodes (4): GraphCache, CacheEntry, LinkedHashMap<>, GraphCacheTest

### Community 14 - "StageNodeSupport / StageBuilder"
Cohesion: 0.14
Nodes (8): StageNodeSupport, BranchBuilder, IssueLevel, ABORTED, FAILED, NONE, UNSTABLE, StageBuilder

### Community 18 - "org.jenkinsci.plugins.workflow.graph.FlowNode / .getStageLog()"
Cohesion: 0.19
Nodes (3): StageLogSegmentSupport, StageLogService, NodeReadResult

## Knowledge Gaps
- **14 isolated node(s):** `ABORTED`, `FAILED`, `NONE`, `UNSTABLE`, `Subway ↔ Timeline (Gantt) Prototype` (+9 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 246 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **20 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `RunGraphDto` connect `RunGraphDto / .extractRunGraph()` to `org.junit.Test / ArgoCdServiceTest.java`, `FleetStagesRestApi.java / net.sf.json.JSONObject`, `.doRuns() / FleetStagesRestApi`, `FailureClusterDto / FleetRunsResponse`, `StageTreeExtractor.java / StageLogService.java`, `ArgoStatusDto / .fetchesAndCachesArgoStatusAndCrashLoopResourceTree()`, `GraphCache / GraphCache.java`, `StageNodeDto / .attachRecursive()`, `ArgoCdService.java / ArgoClusterConfig.java`?**
  _High betweenness centrality (0.178) - this node is a cross-community bridge._
- **What connects `ABORTED`, `FAILED`, `NONE` to the rest of the system?**
  _14 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `org.junit.Test / ArgoCdServiceTest.java` be split into smaller, more focused modules?**
  _Cohesion score 0.056064690026954175 - nodes in this community are weakly interconnected._
- **Why does `FleetStagesConfiguration` connect `FleetStagesConfiguration / .get()` to `org.junit.Test / ArgoCdServiceTest.java`, `FleetStagesRestApi.java / net.sf.json.JSONObject`, `.doRuns() / FleetStagesRestApi`, `com.cloudbees.hudson.plugins.folder.AbstractFolder / hudson.Extension`, `ArgoStatusDto / .fetchesAndCachesArgoStatusAndCrashLoopResourceTree()`, `ArgoCdService.java / ArgoClusterConfig.java`, `ArgoClusterConfig / .queryArgoCluster()`, `FleetStagesRootAction / FleetStagesRootAction.java`, `DownstreamStageAssembler / .resolveUpstreamCauseFallback()`?**
  _High betweenness centrality (0.100) - this node is a cross-community bridge._
- **Should `FleetStagesRestApi.java / net.sf.json.JSONObject` be split into smaller, more focused modules?**
  _Cohesion score 0.05103785103785104 - nodes in this community are weakly interconnected._
- **Why does `FR-10 Argo CD Inline Insert (Variant A)` connect `.doRuns() / FleetStagesRestApi` to `org.junit.Test / ArgoCdServiceTest.java`, `FleetStagesRestApi.java / net.sf.json.JSONObject`, `subway-renderer.js / normalizeStatus()`, `ArgoStatusDto / .fetchesAndCachesArgoStatusAndCrashLoopResourceTree()`, `ArgoClusterConfig / .queryArgoCluster()`, `ArgoCdService / java.net.http.HttpClient`?**
  _High betweenness centrality (0.087) - this node is a cross-community bridge._
- **Should `.doRuns() / FleetStagesRestApi` be split into smaller, more focused modules?**
  _Cohesion score 0.055364314400458976 - nodes in this community are weakly interconnected._