package io.jenkins.plugins.fleetstages.service;

import hudson.model.Item;
import hudson.model.Result;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import io.jenkins.plugins.fleetstages.service.RunMetadataExtractor.RunEnvInfo;
import io.jenkins.plugins.fleetstages.service.StageNodeSupport.BranchBuilder;
import io.jenkins.plugins.fleetstages.service.StageNodeSupport.StageBuilder;
import io.jenkins.plugins.fleetstages.service.StageWaitExtractor.RunWaitInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.actions.ThreadNameAction;
import org.jenkinsci.plugins.workflow.actions.WorkspaceAction;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graphanalysis.ForkScanner;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest;

/**
 * Extracts topological stage nodes, parallel branches, timings, agent nodes, causes, Git metadata,
 * statuses, and scoped error summaries from a {@link WorkflowRun} using {@link ForkScanner}.
 */
public final class StageTreeExtractor {

    private StageTreeExtractor() {
    }

    /**
     * Builds a {@link RunGraphDto} for the given {@link WorkflowRun} scoped to {@code rootFolderFullName}.
     */
    public static RunGraphDto extractRunGraph(WorkflowRun run, String rootFolderFullName) {
        return extractRunGraph(run, rootFolderFullName, resolveContextPrefix());
    }

    /**
     * Builds a {@link RunGraphDto} with an explicit {@code contextPrefix} (pass {@code ""} when caching in {@code GraphCache}).
     */
    public static RunGraphDto extractRunGraph(WorkflowRun run, String rootFolderFullName, String contextPrefix) {
        WorkflowJob job = run.getParent();
        String jobFullName = job.getFullName();
        String app = job.getName();
        String fp = FleetRunIndex.extractFp(rootFolderFullName, jobFullName);
        String uid = computeUid(rootFolderFullName, jobFullName, app, run.getNumber());

        String prefix = contextPrefix != null ? contextPrefix : "";
        String jobUrl = prefix + "/" + job.getUrl();
        String buildUrl = prefix + "/" + run.getUrl();

        boolean building = run.isBuilding();
        String status = FleetRunIndex.resolveRunStatus(run);
        long startTimeMillis = run.getStartTimeInMillis();
        long durationMillis = building
                ? Math.max(0L, System.currentTimeMillis() - startTimeMillis)
                : run.getDuration();

        ExtractionResult extracted = extractStagesWithMetadata(run);
        RunGraphDto dto = new RunGraphDto(
                uid, fp, app, jobFullName, jobUrl, run.getNumber(), buildUrl,
                status, building, startTimeMillis, durationMillis,
                null, 0, extracted.stages);

        dto.setNodeName(extracted.runNodeName);
        dto.setCauseSummary(RunMetadataExtractor.extractCauseSummary(run.getCauses()));
        RunEnvInfo envInfo = RunMetadataExtractor.extractEnvInfo(run, extracted.nodes);
        dto.setBuildUser(envInfo.buildUser);
        dto.setGitBranch(envInfo.branch);
        dto.setGitCommitShort(envInfo.commitShort);
        dto.setGitBranchUrl(envInfo.branchUrl);
        dto.setGitCommitUrl(envInfo.commitUrl);
        dto.setArgoClusterName(envInfo.clusterName);
        dto.setArgoAppName(envInfo.argoAppName);
        dto.setArgoChildApps(envInfo.argoChildApps);
        dto.setArgoStageName(envInfo.argoStageName);
        dto.setTags(envInfo.tags);
        RunMetadataExtractor.TestCounts tests = RunMetadataExtractor.extractTestSummary(run);
        if (tests != null) {
            dto.setTestSummary(tests.total, tests.failed, tests.skipped);
        }
        dto.setQueued(false);
        if (extracted.runWait != null) {
            dto.setWaiting(extracted.runWait.waiting);
            dto.setWaitReason(extracted.runWait.waitReason);
            dto.setWaitTarget(extracted.runWait.waitTarget);
            dto.setWaitMessage(extracted.runWait.waitMessage);
            dto.setWaitPauseMillis(extracted.runWait.pauseMillis);
            dto.setWaitSinceMillis(extracted.runWait.waiting ? extracted.runWait.waitSinceMillis : 0L);
        }
        dto.setCanAbort(building && job.hasPermission(Item.CANCEL));
        dto.setCanRebuild(!building && job.hasPermission(Item.BUILD) && job.isBuildable());
        return dto;
    }

    /**
     * Extracts user-visible pipeline stages in topological start-to-end order,
     * grouping parallel branches under their enclosing parent stage.
     */
    public static List<StageNodeDto> extractStages(WorkflowRun run) {
        return extractStagesWithMetadata(run).stages;
    }

    public static String computeUid(String rootFolderFullName, String jobFullName, String app, int buildNumber) {
        if (rootFolderFullName != null
                && !rootFolderFullName.isEmpty()
                && jobFullName.startsWith(rootFolderFullName + "/")) {
            return jobFullName.substring(rootFolderFullName.length() + 1) + "#" + buildNumber;
        }
        return !jobFullName.isEmpty() ? jobFullName + "#" + buildNumber : app + "#" + buildNumber;
    }

    static String sanitizeErrorSummary(String raw) {
        return StageNodeSupport.sanitizeErrorSummary(raw);
    }

    private static ExtractionResult extractStagesWithMetadata(WorkflowRun run) {
        if (run == null) {
            return new ExtractionResult(Collections.emptyList(), null, Collections.emptyList(), null);
        }
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            long now = System.currentTimeMillis();
            RunWaitInfo runWait = StageWaitExtractor.applyStageWaits(
                    run, Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap(), now);
            return new ExtractionResult(Collections.emptyList(), null, Collections.emptyList(), runWait);
        }
        List<FlowNode> heads = execution.getCurrentHeads();
        if (heads == null || heads.isEmpty()) {
            long now = System.currentTimeMillis();
            RunWaitInfo runWait = StageWaitExtractor.applyStageWaits(
                    run, Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap(), now);
            return new ExtractionResult(Collections.emptyList(), null, Collections.emptyList(), runWait);
        }

        List<FlowNode> nodes = scanTopologically(heads);
        Map<String, BlockEndNode> endNodesByStartId = new HashMap<>();
        Map<String, StageBuilder> allBuildersById = new LinkedHashMap<>();
        Map<String, BranchBuilder> branchesById = new HashMap<>();
        List<StageBuilder> trunkStages = new ArrayList<>();

        for (FlowNode node : nodes) {
            if (node instanceof BlockEndNode) {
                BlockEndNode endNode = (BlockEndNode) node;
                BlockStartNode start = endNode.getStartNode();
                if (start != null) {
                    endNodesByStartId.put(start.getId(), endNode);
                }
            } else if (node instanceof BlockStartNode) {
                classifyStageNode((BlockStartNode) node, allBuildersById, branchesById, trunkStages);
            }
        }

        String runNodeName = StageNodeSupport.applyNodeNames(nodes, allBuildersById);
        if (runNodeName == null) {
            runNodeName = findAnyWorkspaceNode(nodes);
        }
        long now = System.currentTimeMillis();
        RunWaitInfo runWait = StageWaitExtractor.applyStageWaits(
                run, nodes, allBuildersById, endNodesByStartId, now);
        if (allBuildersById.isEmpty()) {
            return new ExtractionResult(Collections.emptyList(), runNodeName, nodes, runWait);
        }

        StageNodeSupport.applyScopedErrorsAndWarnings(nodes, allBuildersById, endNodesByStartId);
        StageNodeSupport.applyStageDescriptions(nodes, allBuildersById);
        filterEmptyPostStages(nodes, trunkStages, allBuildersById, endNodesByStartId);

        boolean runBuilding = run.isBuilding();
        Result runResult = run.getResult();
        List<StageNodeDto> stages = new ArrayList<>(trunkStages.size());
        for (StageBuilder sb : trunkStages) {
            stages.add(StageNodeSupport.buildStageDto(sb, endNodesByStartId, runBuilding, runResult, now));
        }
        return new ExtractionResult(stages, runNodeName, nodes, runWait);
    }

    private static void filterEmptyPostStages(
            List<FlowNode> nodes,
            List<StageBuilder> trunkStages,
            Map<String, StageBuilder> allBuildersById,
            Map<String, BlockEndNode> endNodesByStartId) {
        java.util.Set<String> nonEmptyStageIds = new java.util.HashSet<>();
        for (FlowNode node : nodes) {
            if (node instanceof BlockEndNode) {
                BlockStartNode start = ((BlockEndNode) node).getStartNode();
                if (start != null && allBuildersById.containsKey(start.getId())) {
                    continue;
                }
            }
            if (allBuildersById.containsKey(node.getId())) {
                continue;
            }
            for (BlockStartNode enc : node.getEnclosingBlocks()) {
                if (allBuildersById.containsKey(enc.getId())) {
                    nonEmptyStageIds.add(enc.getId());
                }
            }
        }
        trunkStages.removeIf(sb -> StageNodeSupport.isPostStage(sb.startNode, sb.name)
                && sb.branches.isEmpty()
                && sb.issueLevel == StageNodeSupport.IssueLevel.NONE
                && !nonEmptyStageIds.contains(sb.startNode.getId())
                && endNodesByStartId.containsKey(sb.startNode.getId()));
    }

    private static String findAnyWorkspaceNode(List<FlowNode> nodes) {
        for (FlowNode node : nodes) {
            WorkspaceAction ws = node.getAction(WorkspaceAction.class);
            if (ws != null) {
                String raw = ws.getNode();
                return (raw == null || raw.isBlank()) ? "built-in" : raw.trim();
            }
        }
        return null;
    }

    private static void classifyStageNode(
            BlockStartNode start,
            Map<String, StageBuilder> allBuildersById,
            Map<String, BranchBuilder> branchesById,
            List<StageBuilder> trunkStages) {
        LabelAction label = start.getAction(LabelAction.class);
        if (label == null) {
            return;
        }
        boolean isThreadBranch = label instanceof ThreadNameAction;
        String name = isThreadBranch
                ? ((ThreadNameAction) label).getThreadName()
                : label.getDisplayName();
        if (name == null || name.isBlank() || StageNodeSupport.isSyntheticStage(start, name)) {
            return;
        }

        boolean isPost = !isThreadBranch && StageNodeSupport.isPostStage(start, name);
        String displayName = isPost ? "Post Actions" : name;
        StageBuilder sb = new StageBuilder(start, displayName, isThreadBranch);
        allBuildersById.put(start.getId(), sb);

        BranchBuilder enclosingBranch = null;
        StageBuilder enclosingParentStage = null;
        StageBuilder innermostStage = null;
        for (BlockStartNode enc : start.getEnclosingBlocks()) {
            if (enclosingBranch == null && branchesById.containsKey(enc.getId())) {
                enclosingBranch = branchesById.get(enc.getId());
            }
            StageBuilder candidate = allBuildersById.get(enc.getId());
            if (candidate != null) {
                if (innermostStage == null) {
                    innermostStage = candidate;
                }
                if (enclosingParentStage == null && !candidate.threadBranch) {
                    enclosingParentStage = candidate;
                }
            }
        }

        if (isThreadBranch) {
            BranchBuilder branchBuilder = new BranchBuilder(sb);
            StageBuilder parent = innermostStage != null ? innermostStage : enclosingParentStage;
            if (parent != null) {
                branchesById.put(start.getId(), branchBuilder);
                parent.branches.add(branchBuilder);
            } else {
                trunkStages.add(sb);
            }
        } else if (enclosingBranch != null) {
            enclosingBranch.childStages.add(sb);
        } else {
            trunkStages.add(sb);
        }
    }

    static List<FlowNode> scanRunNodes(WorkflowRun run) {
        if (run == null) {
            return Collections.emptyList();
        }
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return Collections.emptyList();
        }
        List<FlowNode> heads = execution.getCurrentHeads();
        if (heads == null || heads.isEmpty()) {
            return Collections.emptyList();
        }
        return scanTopologically(heads);
    }

    static List<FlowNode> scanTopologically(List<FlowNode> heads) {
        ForkScanner scanner = new ForkScanner();
        scanner.setup(heads);
        List<FlowNode> nodes = new ArrayList<>();
        while (scanner.hasNext()) {
            nodes.add(scanner.next());
        }
        Collections.reverse(nodes);
        return nodes;
    }

    private static String resolveContextPrefix() {
        StaplerRequest req = Stapler.getCurrentRequest();
        if (req == null) {
            return "";
        }
        String ctx = req.getContextPath();
        return (ctx == null || "/".equals(ctx)) ? "" : ctx;
    }

    private static final class ExtractionResult {
        private final List<StageNodeDto> stages;
        private final String runNodeName;
        private final List<FlowNode> nodes;
        private final RunWaitInfo runWait;

        private ExtractionResult(
                List<StageNodeDto> stages, String runNodeName, List<FlowNode> nodes, RunWaitInfo runWait) {
            this.stages = stages;
            this.runNodeName = runNodeName;
            this.nodes = nodes;
            this.runWait = runWait;
        }
    }
}
