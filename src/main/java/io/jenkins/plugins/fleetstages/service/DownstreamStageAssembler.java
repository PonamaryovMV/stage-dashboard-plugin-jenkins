package io.jenkins.plugins.fleetstages.service;

import hudson.model.Cause;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Run;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.index.RunRef;
import io.jenkins.plugins.fleetstages.model.DownstreamRunDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.actions.ThreadNameAction;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.support.steps.build.DownstreamBuildAction;
import org.jenkinsci.plugins.workflow.support.steps.build.DownstreamBuildAction.DownstreamBuild;

/**
 * Resolves downstream {@code build job} executions via {@link DownstreamBuildAction}
 * (with {@link Cause.UpstreamCause} fallback), enforces {@link Item#READ} RBAC,
 * and attaches recursive stage graphs up to {@code maxDepth}.
 */
public final class DownstreamStageAssembler {

    public static final int DEFAULT_MAX_DEPTH = 2;
    public static final int HARD_MAX_DEPTH = 3;
    public static final int DEFAULT_MAX_UPSTREAM_DEPTH = 2;
    public static final int HARD_MAX_UPSTREAM_DEPTH = 5;
    public static final int MAX_DOWNSTREAM_PER_STAGE = 10;

    private DownstreamStageAssembler() {
    }

    /**
     * Builds a complete {@link RunGraphDto} with downstream branches attached up to {@code maxDepth}.
     */
    public static RunGraphDto assembleRunGraph(WorkflowRun run, String rootFolderFullName, int maxDepth) {
        return assembleRunGraph(run, rootFolderFullName, maxDepth, DEFAULT_MAX_UPSTREAM_DEPTH);
    }

    /**
     * Builds a complete {@link RunGraphDto} with downstream and upstream chains attached.
     * Caches assembled trees for completed builds with finished sub-runs (#A13).
     */
    public static RunGraphDto assembleRunGraph(
            WorkflowRun run, String rootFolderFullName, int maxDepth, int maxUpstreamDepth) {
        String runKey = FleetRunIndex.runKey(run);
        int clampedDepth = Math.max(0, Math.min(HARD_MAX_DEPTH, maxDepth));
        int clampedUpstream = Math.max(0, Math.min(HARD_MAX_UPSTREAM_DEPTH, maxUpstreamDepth));
        boolean runCompleted = run != null && !run.isBuilding() && !runKey.isEmpty();
        String assembledKey = null;
        if (runCompleted) {
            String authName = Jenkins.getAuthentication2().getName();
            assembledKey = runKey + "|asm|d=" + clampedDepth + "|u=" + clampedUpstream + "|usr=" + authName;
            RunGraphDto cachedAssembled = GraphCache.get().getCompletedIfPresent(assembledKey);
            if (cachedAssembled != null) {
                return cachedAssembled;
            }
        }

        RunGraphDto base = GraphCache.get().getOrCompute(
                runKey,
                run != null && run.isBuilding(),
                () -> StageTreeExtractor.extractRunGraph(run, rootFolderFullName, ""));
        if (base == null) {
            return null;
        }
        List<StageNodeDto> assembled = attachDownstream(run, base.getStages(), clampedDepth);
        DownstreamSupport.UpstreamChain upstreamChain =
                DownstreamSupport.resolveUpstreamChain(run, clampedUpstream);
        RunGraphDto result = base.withScopeAndPermissions(
                base.getUid(), base.getFp(), base.isCanAbort(), base.isCanRebuild());
        result.setStages(assembled);
        result.setUpstream(upstreamChain.items);
        result.setUpstreamOverflowCount(upstreamChain.overflowCount);
        if (runCompleted && assembledKey != null
                && !hasAnyBuildingSubRun(assembled, upstreamChain.items)) {
            GraphCache.get().putCompleted(assembledKey, result);
        }
        return result;
    }

    private static boolean hasAnyBuildingSubRun(
            List<StageNodeDto> stages, List<io.jenkins.plugins.fleetstages.model.UpstreamRunDto> upstream) {
        if (upstream != null) {
            for (io.jenkins.plugins.fleetstages.model.UpstreamRunDto up : upstream) {
                if (up != null && "RUNNING".equalsIgnoreCase(up.getStatus())) {
                    return true;
                }
            }
        }
        if (stages == null) {
            return false;
        }
        for (StageNodeDto stage : stages) {
            if (stage == null) continue;
            if (stage.getDownstream() != null) {
                for (DownstreamRunDto ds : stage.getDownstream()) {
                    if (ds != null && ("RUNNING".equalsIgnoreCase(ds.getStatus())
                            || hasAnyBuildingSubRun(ds.getStages(), null))) {
                        return true;
                    }
                }
            }
            if (stage.getParallelBranches() != null) {
                for (io.jenkins.plugins.fleetstages.model.ParallelBranchDto br : stage.getParallelBranches()) {
                    if (br != null && hasAnyBuildingSubRun(br.getStages(), null)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Clones {@code stages} and attaches downstream {@code build job} sub-graphs up to {@code maxDepth}.
     */
    public static List<StageNodeDto> attachDownstream(
            WorkflowRun parentRun, List<StageNodeDto> stages, int maxDepth) {
        if (stages == null || stages.isEmpty()) {
            return new ArrayList<>();
        }
        int clampedDepth = Math.max(0, Math.min(HARD_MAX_DEPTH, maxDepth));
        if (parentRun == null || clampedDepth == 0 || !hasDirectDownstream(parentRun)) {
            return stages;
        }
        List<StageNodeDto> cloned = DownstreamSupport.cloneStages(stages);
        Set<String> visitedRuns = new HashSet<>();
        visitedRuns.add(FleetRunIndex.runKey(parentRun));
        attachRecursive(parentRun, cloned, 0, clampedDepth, visitedRuns);
        return cloned;
    }

    private static boolean hasDirectDownstream(WorkflowRun parentRun) {
        DownstreamBuildAction action = parentRun.getAction(DownstreamBuildAction.class);
        if (action != null && !action.getDownstreamBuilds().isEmpty()) {
            return true;
        }
        return !FleetRunIndex.get().getDownstreamRefs(FleetRunIndex.runKey(parentRun)).isEmpty();
    }

    private static void attachRecursive(
            WorkflowRun parentRun,
            List<StageNodeDto> stages,
            int currentDepth,
            int maxDepth,
            Set<String> visitedRuns) {
        if (currentDepth >= maxDepth || parentRun == null || stages.isEmpty()) {
            return;
        }
        Map<String, StageNodeDto> byNodeId = new LinkedHashMap<>();
        DownstreamSupport.indexStages(stages, byNodeId);

        Set<String> wrapperBranchIds = new HashSet<>();
        Map<String, List<DownstreamTarget>> targetsByStage =
                resolveDownstreamTargets(parentRun, stages, byNodeId, wrapperBranchIds);
        if (targetsByStage.isEmpty()) {
            return;
        }

        for (Map.Entry<String, List<DownstreamTarget>> entry : targetsByStage.entrySet()) {
            StageNodeDto stage = byNodeId.get(entry.getKey());
            if (stage == null || entry.getValue().isEmpty()) {
                continue;
            }
            List<DownstreamRunDto> attached = new ArrayList<>();
            int overflow = 0;
            for (DownstreamTarget target : entry.getValue()) {
                if (attached.size() >= MAX_DOWNSTREAM_PER_STAGE) {
                    overflow++;
                    continue;
                }
                DownstreamRunDto dto = buildDownstreamDto(target, currentDepth + 1, maxDepth, visitedRuns);
                if (dto != null) {
                    attached.add(dto);
                }
            }
            if (!attached.isEmpty()) {
                stage.setDownstream(attached);
                stage.setOverflowCount(overflow);
                stage.setIconHint(StageIconMatcher.matchIcon(stage.getName(), true));
                DownstreamSupport.stripConsumedWrapperBranches(stage, wrapperBranchIds);
            }
        }
    }

    private static Map<String, List<DownstreamTarget>> resolveDownstreamTargets(
            WorkflowRun parentRun,
            List<StageNodeDto> trunkStages,
            Map<String, StageNodeDto> byNodeId,
            Set<String> wrapperBranchIds) {
        Map<String, List<DownstreamTarget>> map = new LinkedHashMap<>();
        DownstreamBuildAction action = parentRun.getAction(DownstreamBuildAction.class);
        FlowExecution execution = parentRun.getExecution();
        if (action != null && !action.getDownstreamBuilds().isEmpty() && execution != null) {
            for (DownstreamBuild db : action.getDownstreamBuilds()) {
                String targetJob = db.getJobFullName();
                Integer targetBuild = db.getBuildNumber();
                if (targetJob == null || targetBuild == null) {
                    continue;
                }
                String stageId = findEnclosingStageId(execution, db.getFlowNodeId(), byNodeId, wrapperBranchIds);
                if (stageId == null) {
                    stageId = trunkStages.get(trunkStages.size() - 1).getNodeId();
                }
                map.computeIfAbsent(stageId, k -> new ArrayList<>())
                        .add(new DownstreamTarget(targetJob, targetBuild));
            }
            return map;
        }
        return resolveUpstreamCauseFallback(parentRun, trunkStages);
    }

    private static Map<String, List<DownstreamTarget>> resolveUpstreamCauseFallback(
            WorkflowRun parentRun, List<StageNodeDto> trunkStages) {
        Map<String, List<DownstreamTarget>> map = new LinkedHashMap<>();
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null || parentRun.getParent() == null) {
            return map;
        }
        String parentKey = FleetRunIndex.runKey(parentRun);
        List<RunRef> candidates = FleetRunIndex.get().getDownstreamRefs(parentKey);
        if (candidates.isEmpty()) {
            return map;
        }
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        String hubPattern = cfg != null ? cfg.getDownstreamStagePatterns() : null;
        String stageId = findFallbackStageId(trunkStages, hubPattern);

        for (RunRef ref : candidates) {
            if (parentKey.equals(ref.getKey())) {
                continue;
            }
            map.computeIfAbsent(stageId, k -> new ArrayList<>())
                    .add(new DownstreamTarget(ref.getJobFullName(), ref.getBuildNumber()));
        }
        return map;
    }

    private static String findEnclosingStageId(
            FlowExecution execution,
            String flowNodeId,
            Map<String, StageNodeDto> byNodeId,
            Set<String> wrapperBranchIds) {
        FlowNode node;
        try {
            node = execution.getNode(flowNodeId);
        } catch (Exception ex) {
            return null;
        }
        if (node == null) {
            return null;
        }
        String fallbackThreadId = null;
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            LabelAction label = enc.getAction(LabelAction.class);
            if (label == null || !byNodeId.containsKey(enc.getId())) {
                continue;
            }
            if (label instanceof ThreadNameAction) {
                if (fallbackThreadId == null) {
                    fallbackThreadId = enc.getId();
                }
                wrapperBranchIds.add(enc.getId());
            } else {
                return enc.getId();
            }
        }
        return fallbackThreadId;
    }

    private static String findFallbackStageId(List<StageNodeDto> stages, String hubPattern) {
        for (StageNodeDto stage : stages) {
            if (StageIconMatcher.isConfiguredDownstreamHub(stage.getName(), hubPattern)) {
                return stage.getNodeId();
            }
        }
        return stages.get(stages.size() - 1).getNodeId();
    }

    private static DownstreamRunDto buildDownstreamDto(
            DownstreamTarget target, int nextDepth, int maxDepth, Set<String> visitedRuns) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null) {
            return null;
        }
        Job<?, ?> childJob = jenkins.getItemByFullName(target.jobFullName, Job.class);
        if (childJob == null) {
            return DownstreamSupport.existsUnderSystem(jenkins, target.jobFullName)
                    ? DownstreamSupport.restrictedDto() : null;
        }
        if (!childJob.hasPermission(Item.READ)) {
            return DownstreamSupport.restrictedDto();
        }
        Run<?, ?> childRun = childJob.getBuildByNumber(target.buildNumber);
        if (childRun == null) {
            return null;
        }

        String childKey = target.jobFullName + "#" + target.buildNumber;
        boolean building = childRun.isBuilding();
        long durationMillis = building
                ? Math.max(0L, System.currentTimeMillis() - childRun.getStartTimeInMillis())
                : childRun.getDuration();
        String buildUrl = DownstreamSupport.resolveContextPrefix() + "/" + childRun.getUrl();

        if (childRun instanceof WorkflowRun) {
            WorkflowRun wfChild = (WorkflowRun) childRun;
            String status = FleetRunIndex.resolveRunStatus(wfChild);
            RunGraphDto childGraph = GraphCache.get().getOrCompute(
                    childKey, building, () -> StageTreeExtractor.extractRunGraph(wfChild, "", ""));
            List<StageNodeDto> childStages = childGraph != null
                    ? DownstreamSupport.cloneStages(childGraph.getStages()) : new ArrayList<>();
            if (nextDepth < maxDepth && visitedRuns.add(childKey)) {
                try {
                    attachRecursive(wfChild, childStages, nextDepth, maxDepth, visitedRuns);
                } finally {
                    visitedRuns.remove(childKey);
                }
            }
            DownstreamRunDto dto = new DownstreamRunDto(
                    target.jobFullName, childJob.getDisplayName(), target.buildNumber,
                    buildUrl, status, durationMillis, false, childStages);
            dto.setStartTimeMillis(childRun.getStartTimeInMillis());
            dto.setBuildDisplayName(childRun.getDisplayName());
            return dto;
        }

        DownstreamRunDto dto = new DownstreamRunDto(
                target.jobFullName, childJob.getDisplayName(), target.buildNumber,
                buildUrl, DownstreamSupport.resolveGenericStatus(childRun),
                durationMillis, false, Collections.emptyList());
        dto.setStartTimeMillis(childRun.getStartTimeInMillis());
        dto.setBuildDisplayName(childRun.getDisplayName());
        return dto;
    }

    private static final class DownstreamTarget {
        private final String jobFullName;
        private final int buildNumber;

        private DownstreamTarget(String jobFullName, int buildNumber) {
            this.jobFullName = jobFullName;
            this.buildNumber = buildNumber;
        }
    }
}
