# Graph Report - stage-dashboard-plugin-jenkins  (2026-12-12)

## Corpus Check
- 55 files · ~39,477 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 741 nodes · 1863 edges · 39 communities (8 shown, 31 thin omitted)
- Extraction: 93% EXTRACTED · 7% INFERRED · 0% AMBIGUOUS · INFERRED: 132 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- Stage Log & Segment Service
- Jenkins Actions & Jelly Views
- GraphCache & Cache Tests
- Run Index & Queue Collector
- FleetNoteStep Callout Extension
- Frontend Subway UI & Log Drawer
- StageNodeSupport & Parallel Builder
- RunGraph & FleetRuns DTOs
- REST API & Global Config
- Auxiliary Refs 9
- Jenkins Actions & Jelly Views (10)
- Auxiliary Refs 11
- RingBuffer & RunRef Indexing
- Auxiliary Refs 13
- Stage Log & Segment Service (14)
- Jenkins Actions & Jelly Views (16)
- Run Index & Queue Collector (17)
- Auxiliary Refs 18
- Jenkins Actions & Jelly Views (20)
- Stage Log & Segment Service (21)
- Jenkins Actions & Jelly Views (22)
- Stage Log & Segment Service (23)
- RunGraph & FleetRuns DTOs (24)
- StageTreeExtractor & Docs
- StageTreeExtractor & Docs (27)
- Run Metadata & Git Extractor
- Downstream Assembly & Stage DTOs
- Auxiliary Refs 31
- Job, Queue & Action Tests
- Auxiliary Refs 34
- Auxiliary Refs 35
- Auxiliary Refs 36
- Auxiliary Refs 37
- Auxiliary Refs 38

## God Nodes (most connected - your core abstractions)
1. `RunGraphDto` - 74 edges
2. `StageNodeDto` - 61 edges
3. `FleetRunIndex` - 29 edges
4. `StageLogSegmentDto` - 26 edges
5. `FleetStagesConfiguration` - 23 edges
6. `StageLogDto` - 23 edges
7. `FleetStagesRestApi` - 21 edges
8. `DownstreamRunDto` - 21 edges
9. `createApp()` - 20 edges
10. `StageNodeSupport` - 19 edges

## Surprising Connections (you probably didn't know these)
- `README Plugin Guide & Jenkinsfile Examples (RU)` --references--> `FleetNoteStep`  [EXTRACTED]
  README.md → src/main/java/io/jenkins/plugins/fleetstages/step/FleetNoteStep.java
- `README Plugin Guide & Jenkinsfile Examples (RU)` --references--> `FleetStagesConfiguration`  [EXTRACTED]
  README.md → src/main/java/io/jenkins/plugins/fleetstages/config/FleetStagesConfiguration.java
- `StageNodeDto` --references--> `FleetStageNoteAction`  [EXTRACTED]
  src/main/java/io/jenkins/plugins/fleetstages/model/StageNodeDto.java → src/main/java/io/jenkins/plugins/fleetstages/model/FleetStageNoteAction.java
- `ExtractionResult` --references--> `StageNodeDto`  [EXTRACTED]
  src/main/java/io/jenkins/plugins/fleetstages/service/StageTreeExtractor.java → src/main/java/io/jenkins/plugins/fleetstages/model/StageNodeDto.java
- `CacheEntry` --references--> `RunGraphDto`  [EXTRACTED]
  src/main/java/io/jenkins/plugins/fleetstages/index/GraphCache.java → src/main/java/io/jenkins/plugins/fleetstages/model/RunGraphDto.java

## Import Cycles
- None detected.

## Communities (39 total, 31 thin omitted)

### Community 0 - "Stage Log & Segment Service"
Cohesion: 0.06
Nodes (4): FleetStagesRestApiTest, DownstreamStageAssemblerTest, StageLogServiceTest, FleetNoteStepTest

### Community 1 - "Jenkins Actions & Jelly Views"
Cohesion: 0.07
Nodes (50): CONTEXT.md Architecture Summary, FEATURES.md Capabilities Inventory (RU), applyZoom(), attachPanHandlers(), attachTooltipHandlers(), getJenkinsCrumb(), nextZoomStep(), postRunAction() (+42 more)

### Community 2 - "GraphCache & Cache Tests"
Cohesion: 0.09
Nodes (6): GraphCache, CacheEntry, LinkedHashMap<>, StageIconMatcher, GraphCacheTest, StageIconMatcherTest

### Community 3 - "Run Index & Queue Collector"
Cohesion: 0.12
Nodes (3): FleetRunIndex, FleetRunListener, FleetRunIndexTest

### Community 4 - "FleetNoteStep Callout Extension"
Cohesion: 0.08
Nodes (4): FleetStageNoteAction, FleetNoteStep, DescriptorImpl, Execution

### Community 5 - "Frontend Subway UI & Log Drawer"
Cohesion: 0.15
Nodes (33): ALLOWED_HINTS, escapeXml(), normalizeStatus(), renderHubNode(), renderReasonPill(), renderStageNode(), sanitizeIconHint(), semanticGlyph() (+25 more)

### Community 6 - "StageNodeSupport & Parallel Builder"
Cohesion: 0.14
Nodes (8): StageNodeSupport, BranchBuilder, IssueLevel, ABORTED, FAILED, NONE, UNSTABLE, StageBuilder

### Community 12 - "RingBuffer & RunRef Indexing"
Cohesion: 0.13
Nodes (3): FolderRingBuffer, LinkedHashMap<>, RunRef

## Knowledge Gaps
- **10 isolated node(s):** `io.jenkins.plugins:fleet-stages`, `ABORTED`, `FAILED`, `NONE`, `UNSTABLE` (+5 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 172 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **31 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `RunGraphDto` connect `RunGraph & FleetRuns DTOs` to `Stage Log & Segment Service`, `GraphCache & Cache Tests`, `Auxiliary Refs 9`, `Run Index & Queue Collector (17)`, `RunGraph & FleetRuns DTOs (19)`, `RunGraph & FleetRuns DTOs (24)`, `Auxiliary Refs 26`?**
  _High betweenness centrality (0.174) - this node is a cross-community bridge._
- **What connects `io.jenkins.plugins:fleet-stages`, `ABORTED`, `FAILED` to the rest of the system?**
  _10 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Stage Log & Segment Service` be split into smaller, more focused modules?**
  _Cohesion score 0.06207044673539519 - nodes in this community are weakly interconnected._
- **Why does `FleetStagesJobAction` connect `Jenkins Actions & Jelly Views (22)` to `Stage Log & Segment Service`, `Jenkins Actions & Jelly Views`, `Jenkins Actions & Jelly Views (10)`, `Jenkins Actions & Jelly Views (16)`, `Jenkins Actions & Jelly Views (20)`?**
  _High betweenness centrality (0.162) - this node is a cross-community bridge._
- **Should `Jenkins Actions & Jelly Views` be split into smaller, more focused modules?**
  _Cohesion score 0.07010402532790593 - nodes in this community are weakly interconnected._
- **Why does `StageNodeDto` connect `Auxiliary Refs 9` to `Stage Log & Segment Service`, `Run Index & Queue Collector`, `FleetNoteStep Callout Extension`, `StageNodeSupport & Parallel Builder`, `RunGraph & FleetRuns DTOs`, `Auxiliary Refs 11`, `Auxiliary Refs 18`, `RunGraph & FleetRuns DTOs (19)`, `StageTreeExtractor & Docs`, `StageTreeExtractor & Docs (27)`, `StageNodeSupport & Parallel Builder (28)`, `Downstream Assembly & Stage DTOs`, `Auxiliary Refs 31`?**
  _High betweenness centrality (0.140) - this node is a cross-community bridge._
- **Should `GraphCache & Cache Tests` be split into smaller, more focused modules?**
  _Cohesion score 0.08773784355179703 - nodes in this community are weakly interconnected._