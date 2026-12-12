# Graph Report - stage-dashboard-plugin-jenkins  (2026-12-12)

## Corpus Check
- 51 files · ~34,683 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 688 nodes · 1694 edges · 35 communities (11 shown, 24 thin omitted)
- Extraction: 93% EXTRACTED · 7% INFERRED · 0% AMBIGUOUS · INFERRED: 116 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- Run Metadata & Git Extractor
- Run Index & Queue Collector
- FleetNoteStep Callout Extension
- StageTreeExtractor & Docs
- FleetNoteStep Callout Extension (4)
- Run Index & Queue Collector (5)
- Jenkins Actions & Jelly Views
- Frontend Subway UI & Actions
- Stage Log Diagnostics Service
- RunGraph & FleetRuns DTOs
- REST API & Global Config
- GraphCache & Cache Tests
- Auxiliary Refs 12
- Auxiliary Refs 13
- RingBuffer & RunRef Indexing
- Run Index & Queue Collector (15)
- Auxiliary Refs 16
- RunGraph & FleetRuns DTOs (18)
- StageTreeExtractor & Docs (19)
- Run Metadata & Git Extractor (21)
- Downstream Assembly & Stage DTOs
- Auxiliary Refs 23
- Auxiliary Refs 24
- Auxiliary Refs 25
- Auxiliary Refs 26
- Auxiliary Refs 27
- Downstream Assembly & Stage DTOs (28)
- Run Index & Queue Collector (29)
- GraphCache & Cache Tests (30)
- Auxiliary Refs 31
- StageTreeExtractor & Docs (33)
- Auxiliary Refs 34

## God Nodes (most connected - your core abstractions)
1. `RunGraphDto` - 74 edges
2. `StageNodeDto` - 62 edges
3. `FleetRunIndex` - 29 edges
4. `FleetStagesRestApi` - 25 edges
5. `FleetStagesConfiguration` - 23 edges
6. `DownstreamRunDto` - 21 edges
7. `createApp()` - 21 edges
8. `StageNodeSupport` - 19 edges
9. `StageLogDto` - 19 edges
10. `FleetNoteStep` - 16 edges

## Surprising Connections (you probably didn't know these)
- `FleetStagesRestApi` --implements--> `GET api/runs Contract`  [INFERRED]
  src/main/java/io/jenkins/plugins/fleetstages/api/FleetStagesRestApi.java → TZ_ARCHITECTURE_JENKINS_FLEET_STAGES.md
- `FleetStagesRestApi` --implements--> `GET api/stage-log Contract`  [INFERRED]
  src/main/java/io/jenkins/plugins/fleetstages/api/FleetStagesRestApi.java → TZ_ARCHITECTURE_JENKINS_FLEET_STAGES.md
- `CONTEXT.md Architecture Summary` --references--> `FleetStagesRestApi`  [EXTRACTED]
  CONTEXT.md → src/main/java/io/jenkins/plugins/fleetstages/api/FleetStagesRestApi.java
- `FEATURES.md Capabilities Inventory (RU)` --references--> `FleetStagesRestApi`  [EXTRACTED]
  FEATURES.md → src/main/java/io/jenkins/plugins/fleetstages/api/FleetStagesRestApi.java
- `README Plugin Guide & Jenkinsfile Examples (RU)` --references--> `FleetStagesConfiguration`  [EXTRACTED]
  README.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesConfiguration.java

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **FR-21 FleetNoteStep Stage Callout Pipeline** — src_main_java_io_jenkins_plugins_fleetstages_step_fleetnotestep_fleetnotestep, src_main_java_io_jenkins_plugins_fleetstages_model_fleetstagenoteaction_fleetstagenoteaction, src_main_java_io_jenkins_plugins_fleetstages_service_stagenodesupport_stagenodesupport, src_main_java_io_jenkins_plugins_fleetstages_model_stagenodedto_stagenodedto, src_main_webapp_js_subway_renderer, src_test_java_io_jenkins_plugins_fleetstages_step_fleetnotesteptest_fleetnotesteptest [EXTRACTED 1.00]

## Communities (35 total, 24 thin omitted)

### Community 0 - "Run Metadata & Git Extractor"
Cohesion: 0.05
Nodes (5): FleetStagesFolderAction, FleetStagesFolderActionFactory, FleetStagesJobAction, FleetStagesJobActionFactory, FleetStagesConfiguration

### Community 2 - "FleetNoteStep Callout Extension"
Cohesion: 0.10
Nodes (6): FleetStagesJobAndActionsTest, FleetStagesRestApiTest, DownstreamStageAssemblerTest, StageIconMatcherTest, StageLogServiceTest, FleetNoteStepTest

### Community 3 - "StageTreeExtractor & Docs"
Cohesion: 0.08
Nodes (10): StageNodeSupport, BranchBuilder, IssueLevel, ABORTED, FAILED, NONE, UNSTABLE, StageBuilder (+2 more)

### Community 4 - "FleetNoteStep Callout Extension (4)"
Cohesion: 0.07
Nodes (8): Docker Maven Build Environment, CONTEXT.md Architecture Summary, FEATURES.md Capabilities Inventory (RU), README Plugin Guide & Jenkinsfile Examples (RU), FleetStageNoteAction, FleetNoteStep, DescriptorImpl, Execution

### Community 5 - "Run Index & Queue Collector (5)"
Cohesion: 0.12
Nodes (3): FleetRunIndex, FleetRunListener, FleetRunIndexTest

### Community 6 - "Jenkins Actions & Jelly Views"
Cohesion: 0.12
Nodes (25): applyZoom(), attachPanHandlers(), getJenkinsCrumb(), nextZoomStep(), postRunAction(), ZOOM_STEPS, createApp(), fetchRuns() (+17 more)

### Community 7 - "Frontend Subway UI & Actions"
Cohesion: 0.15
Nodes (33): ALLOWED_HINTS, escapeXml(), normalizeStatus(), renderHubNode(), renderReasonPill(), renderStageNode(), sanitizeIconHint(), semanticGlyph() (+25 more)

### Community 8 - "Stage Log Diagnostics Service"
Cohesion: 0.10
Nodes (4): StageLogDto, StageLogService, NodeReadResult, TailResult

### Community 10 - "REST API & Global Config"
Cohesion: 0.18
Nodes (4): FleetStagesRootAction, FleetStagesRestApi, GET api/runs Contract, GET api/stage-log Contract

### Community 11 - "GraphCache & Cache Tests"
Cohesion: 0.19
Nodes (4): GraphCache, CacheEntry, LinkedHashMap<>, GraphCacheTest

### Community 14 - "RingBuffer & RunRef Indexing"
Cohesion: 0.13
Nodes (3): FolderRingBuffer, LinkedHashMap<>, RunRef

## Knowledge Gaps
- **18 isolated node(s):** `io.jenkins.plugins:fleet-stages`, `ABORTED`, `FAILED`, `NONE`, `UNSTABLE` (+13 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 169 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **24 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `RunGraphDto` connect `RunGraph & FleetRuns DTOs` to `Run Index & Queue Collector`, `FleetNoteStep Callout Extension`, `StageTreeExtractor & Docs`, `GraphCache & Cache Tests`, `Auxiliary Refs 12`, `Run Index & Queue Collector (15)`, `RunGraph & FleetRuns DTOs (17)`, `RunGraph & FleetRuns DTOs (18)`, `Auxiliary Refs 20`?**
  _High betweenness centrality (0.187) - this node is a cross-community bridge._
- **What connects `io.jenkins.plugins:fleet-stages`, `ABORTED`, `FAILED` to the rest of the system?**
  _18 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Run Metadata & Git Extractor` be split into smaller, more focused modules?**
  _Cohesion score 0.05048076923076923 - nodes in this community are weakly interconnected._
- **Why does `StageNodeDto` connect `Auxiliary Refs 12` to `Run Index & Queue Collector`, `FleetNoteStep Callout Extension`, `StageTreeExtractor & Docs`, `FleetNoteStep Callout Extension (4)`, `Run Index & Queue Collector (5)`, `RunGraph & FleetRuns DTOs`, `Auxiliary Refs 13`, `Auxiliary Refs 16`, `RunGraph & FleetRuns DTOs (17)`, `StageTreeExtractor & Docs (19)`, `Downstream Assembly & Stage DTOs`, `Auxiliary Refs 23`?**
  _High betweenness centrality (0.162) - this node is a cross-community bridge._
- **Should `Run Index & Queue Collector` be split into smaller, more focused modules?**
  _Cohesion score 0.06605222734254992 - nodes in this community are weakly interconnected._
- **Why does `FEATURES.md Capabilities Inventory (RU)` connect `FleetNoteStep Callout Extension (4)` to `REST API & Global Config`, `Downstream Assembly & Stage DTOs`, `Frontend Subway UI & Actions`?**
  _High betweenness centrality (0.118) - this node is a cross-community bridge._
- **Should `FleetNoteStep Callout Extension` be split into smaller, more focused modules?**
  _Cohesion score 0.09526592635885447 - nodes in this community are weakly interconnected._