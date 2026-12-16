# Jenkins Fleet Stages

Pipeline stage visualization and live deployment topology for Jenkins runs.

## Argo CD Topology

**Root Application**:
An Argo CD application explicitly bound to a Jenkins pipeline run as the entry point of its deployment tree. It is either an **App of Apps** or a **Leaf Application**.
_Avoid_: Main app, parent app, target app

**App of Apps**:
A **Root Application** whose managed resources include one or more **Child Application** objects.
_Avoid_: Umbrella app, bootstrap app, meta-app

**Leaf Application**:
A **Root Application** that manages Kubernetes resources directly and has no **Child Application** objects.
_Avoid_: End app, terminal app, plain app

**Child Application**:
An Argo CD application managed directly (depth 1) by an **App of Apps**.
_Avoid_: Sub-app, nested app

## Jenkins Surfaces

**Job Page**:
The main page of a `WorkflowJob` (`/job/<name>/`) displaying recent builds and the compact job-level Fleet Stages panel.
_Avoid_: Pipeline status page

**Build Status Page**:
The status page of a specific `WorkflowRun` (`/job/<name>/<buildNumber>/`) displaying the stage graph for that single build.
_Avoid_: Job page, pipeline status link

## Graph Views

**Subway View**:
The default horizontal SVG metro-style pipeline graph with parallel forks, inline **Downstream** sub-pipelines, and expandable **Argo CD** resource trees.
_Avoid_: Metro graph, default SVG

**Accessible Tile View**:
A high-legibility pipeline view rendering top-level stages and **Parallel** branches as large shape-coded tiles (Variant B) with prominent duration text, without nested **Downstream** stage trees.
_Avoid_: Blind mode, card graph, large mode

## Stage Icons

**Icon Mapping Rule**:
A globally configured rule that matches a pipeline stage name (by substring, exact match, or regular expression) to a **Semantic Icon**, evaluated in list order before built-in defaults.
_Avoid_: Regex line, custom icon string

**Semantic Icon**:
A status-colored vector glyph rendered inside a stage node or downstream hub in **Subway View**; its shape identifies the tool or stage type while its color reflects the execution status.
_Avoid_: Brand badge, colored logo
