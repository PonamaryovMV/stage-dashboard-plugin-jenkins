package io.jenkins.plugins.fleetstages.service;

import hudson.model.Result;
import io.jenkins.plugins.fleetstages.model.FleetStageDescriptionAction;
import io.jenkins.plugins.fleetstages.model.FleetStageNoteAction;
import io.jenkins.plugins.fleetstages.model.ParallelBranchDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import io.jenkins.plugins.fleetstages.step.FleetStageDescriptionStep;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jenkinsci.plugins.pipeline.StageStatus;
import org.jenkinsci.plugins.pipeline.SyntheticStage;
import org.jenkinsci.plugins.workflow.actions.ArgumentsAction;
import org.jenkinsci.plugins.workflow.actions.ErrorAction;
import org.jenkinsci.plugins.workflow.actions.TagsAction;
import org.jenkinsci.plugins.workflow.actions.TimingAction;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.actions.WorkspaceAction;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.steps.FlowInterruptedException;

/**
 * Package-private helper for stage status, timing, synthetic filtering, parallel grouping,
 * agent node attribution, and scoped error attribution.
 */
final class StageNodeSupport {

    private static final int MAX_ERROR_SUMMARY_LENGTH = 120;
    private static final String STAGE_DESC_ENV_PREFIX = "fleet_stage_description=";

    private StageNodeSupport() {
    }

    static void applyScopedErrorsAndWarnings(
            List<FlowNode> nodes,
            Map<String, StageBuilder> stageCandidates,
            Map<String, BlockEndNode> endNodesByStartId) {
        for (FlowNode node : nodes) {
            ErrorAction errAction = node.getAction(ErrorAction.class);
            WarningAction warnAction = node.getAction(WarningAction.class);
            if (errAction == null && warnAction == null) {
                continue;
            }
            List<StageBuilder> enclosingStages = collectEnclosingStages(node, stageCandidates);
            if (enclosingStages.isEmpty()) {
                continue;
            }
            if (errAction != null) {
                Throwable err = errAction.getError();
                IssueLevel level = classifyError(err);
                String summary = extractErrorMessage(err);
                for (StageBuilder sb : enclosingStages) {
                    if (isSkippedStage(sb.startNode)) {
                        continue;
                    }
                    if (isErrorCaughtBeforeStage(node, sb, endNodesByStartId)) {
                        sb.recordCaughtErrorSummary(summary);
                    } else {
                        sb.recordIssue(level, summary);
                    }
                }
            }
            if (warnAction != null) {
                IssueLevel level = classifyWarning(warnAction.getResult());
                String summary = sanitizeErrorSummary(warnAction.getMessage());
                for (StageBuilder sb : enclosingStages) {
                    if (!isSkippedStage(sb.startNode)) {
                        sb.recordIssue(level, summary);
                    }
                }
            }
        }
    }

    /**
     * Returns true when an {@link ErrorAction} on {@code node} was caught inside {@code sb}
     * (by {@code try/catch}, {@code catchError}, {@code warnError}, etc.) and did not escape
     * the stage or an already-completed inner block.
     */
    private static boolean isErrorCaughtBeforeStage(
            FlowNode node, StageBuilder sb, Map<String, BlockEndNode> endNodesByStartId) {
        if (endNodesByStartId == null) {
            return false;
        }
        String stageId = sb.startNode.getId();
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            if (stageId.equals(enc.getId())) {
                break;
            }
            BlockEndNode encEnd = endNodesByStartId.get(enc.getId());
            if (encEnd != null && encEnd.getAction(ErrorAction.class) == null) {
                return true;
            }
        }
        BlockEndNode stageEnd = endNodesByStartId.get(stageId);
        return stageEnd != null && stageEnd.getAction(ErrorAction.class) == null;
    }

    static String applyNodeNames(
            List<FlowNode> nodes, Map<String, StageBuilder> allBuildersById) {
        String runNodeName = null;
        for (FlowNode node : nodes) {
            WorkspaceAction ws = node.getAction(WorkspaceAction.class);
            if (ws == null) {
                continue;
            }
            String normalized = normalizeNodeName(ws.getNode());
            if (runNodeName == null) {
                runNodeName = normalized;
            }
            for (StageBuilder sb : collectEnclosingStages(node, allBuildersById)) {
                if (sb.nodeName == null) {
                    sb.nodeName = normalized;
                }
            }
        }
        for (StageBuilder sb : allBuildersById.values()) {
            if (sb.nodeName == null) {
                for (BlockStartNode enc : sb.startNode.getEnclosingBlocks()) {
                    WorkspaceAction ws = enc.getAction(WorkspaceAction.class);
                    if (ws != null) {
                        sb.nodeName = normalizeNodeName(ws.getNode());
                        break;
                    }
                }
            }
        }
        return runNodeName;
    }

    static StageNodeDto buildStageDto(
            StageBuilder sb,
            Map<String, BlockEndNode> endNodesByStartId,
            boolean runBuilding,
            Result runResult,
            long now) {
        BlockEndNode endNode = endNodesByStartId.get(sb.startNode.getId());
        long startTimeMillis = getTimingMillis(sb.startNode);
        long durationMillis = computeDuration(sb.startNode, endNode, runBuilding, now);
        String status = resolveStageStatus(sb, endNode, runBuilding, runResult);
        String iconHint = StageIconMatcher.matchIcon(sb.name, false);

        List<ParallelBranchDto> branchDtos = new ArrayList<>(sb.branches.size());
        for (BranchBuilder bb : sb.branches) {
            List<StageNodeDto> branchStages = new ArrayList<>();
            if (bb.childStages.isEmpty()) {
                branchStages.add(buildStageDto(bb.threadBuilder, endNodesByStartId, runBuilding, runResult, now));
            } else {
                for (StageBuilder child : bb.childStages) {
                    branchStages.add(buildStageDto(child, endNodesByStartId, runBuilding, runResult, now));
                }
            }
            branchDtos.add(new ParallelBranchDto(bb.threadBuilder.name, branchStages));
        }

        StageNodeDto dto = new StageNodeDto(
                sb.startNode.getId(), sb.name, status, durationMillis, iconHint,
                sb.resolveErrorSummary(), Collections.emptyList(), branchDtos, 0, sb.nodeName);
        dto.setStartTimeMillis(startTimeMillis);
        List<FleetStageNoteAction> notes = sb.startNode.getActions(FleetStageNoteAction.class);
        if (!notes.isEmpty()) {
            dto.setNote(notes.get(notes.size() - 1));
        }
        List<FleetStageDescriptionAction> descs = sb.startNode.getActions(FleetStageDescriptionAction.class);
        if (!descs.isEmpty()) {
            dto.setDescription(descs.get(descs.size() - 1).getDescription());
        } else if (sb.description != null) {
            dto.setDescription(sb.description);
        }
        long clampedPause = durationMillis > 0L ? Math.min(sb.pauseMillis, durationMillis) : sb.pauseMillis;
        dto.setPauseMillis(clampedPause);
        boolean activeWait = sb.waiting && "RUNNING".equals(status);
        dto.setWaitSinceMillis(activeWait ? sb.waitSinceMillis : 0L);
        dto.setWaitReason(sb.waitReason);
        dto.setWaitTarget(sb.waitTarget);
        dto.setWaiting(activeWait);
        return dto;
    }

    /**
     * Extracts {@code fleet_stage_description=...} from stage-scoped {@code environment { ... }} / {@code withEnv} blocks (#A73).
     */
    static void applyStageDescriptions(
            List<FlowNode> nodes, Map<String, StageBuilder> allBuildersById) {
        for (FlowNode node : nodes) {
            Map<String, Object> args = ArgumentsAction.getFilteredArguments(node);
            if (args == null || args.isEmpty()) {
                continue;
            }
            String found = extractDescriptionFromEnvOverrides(args.get("overrides"));
            if (found == null) {
                continue;
            }
            for (BlockStartNode enc : node.getEnclosingBlocks()) {
                StageBuilder sb = allBuildersById.get(enc.getId());
                if (sb != null) {
                    sb.description = found;
                    break;
                }
            }
        }
    }

    private static String extractDescriptionFromEnvOverrides(Object overridesObj) {
        if (!(overridesObj instanceof Collection<?>)) {
            return null;
        }
        String matched = null;
        for (Object item : (Collection<?>) overridesObj) {
            if (!(item instanceof String)) {
                continue;
            }
            String entry = (String) item;
            if (entry.length() > STAGE_DESC_ENV_PREFIX.length()
                    && entry.substring(0, STAGE_DESC_ENV_PREFIX.length())
                            .toLowerCase(Locale.ROOT).equals(STAGE_DESC_ENV_PREFIX)) {
                String clean = FleetStageDescriptionStep.sanitize(
                        entry.substring(STAGE_DESC_ENV_PREFIX.length()));
                if (clean != null) {
                    matched = clean;
                }
            }
        }
        return matched;
    }

    static boolean isPostStage(BlockStartNode start, String name) {
        if ("Declarative: Post Actions".equals(name)) {
            return true;
        }
        TagsAction tags = start.getAction(TagsAction.class);
        return tags != null && SyntheticStage.getPost().equals(tags.getTagValue(SyntheticStage.TAG_NAME));
    }

    static boolean isSyntheticStage(BlockStartNode start, String name) {
        if (isPostStage(start, name)) {
            return false;
        }
        if (name.startsWith("Declarative: ")) {
            return true;
        }
        TagsAction tags = start.getAction(TagsAction.class);
        return tags != null && tags.getTagValue(SyntheticStage.TAG_NAME) != null;
    }

    static long computeDuration(
            BlockStartNode startNode, BlockEndNode endNode, boolean runBuilding, long now) {
        long startMs = getTimingMillis(startNode);
        if (startMs <= 0L) return 0L;
        if (endNode != null) {
            long endMs = getTimingMillis(endNode);
            return endMs >= startMs ? (endMs - startMs) : 0L;
        }
        return runBuilding ? Math.max(0L, now - startMs) : 0L;
    }

    static String resolveStageStatus(
            StageBuilder sb, BlockEndNode endNode, boolean runBuilding, Result runResult) {
        if (isSkippedStage(sb.startNode)) return "SKIPPED";
        if (sb.issueLevel == IssueLevel.FAILED) return "FAILED";
        if (sb.issueLevel == IssueLevel.ABORTED) return "ABORTED";
        if (sb.issueLevel == IssueLevel.UNSTABLE) return "UNSTABLE";
        if (endNode == null && runBuilding) return "RUNNING";
        if (endNode == null && !runBuilding) {
            if (Result.ABORTED.equals(runResult) || Result.NOT_BUILT.equals(runResult)) return "ABORTED";
            if (Result.FAILURE.equals(runResult)) return "FAILED";
        }
        return "SUCCESS";
    }

    static String sanitizeErrorSummary(String raw) {
        if (raw == null) return null;
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) return null;
        return cleaned.length() > MAX_ERROR_SUMMARY_LENGTH
                ? cleaned.substring(0, MAX_ERROR_SUMMARY_LENGTH - 3) + "..."
                : cleaned;
    }

    private static String normalizeNodeName(String raw) {
        return (raw == null || raw.isBlank()) ? "built-in" : raw.trim();
    }

    private static List<StageBuilder> collectEnclosingStages(
            FlowNode node, Map<String, StageBuilder> stageCandidates) {
        List<StageBuilder> matched = new ArrayList<>();
        StageBuilder direct = stageCandidates.get(node.getId());
        if (direct != null) matched.add(direct);
        if (node instanceof BlockEndNode) {
            BlockStartNode start = ((BlockEndNode) node).getStartNode();
            if (start != null) {
                StageBuilder closedStage = stageCandidates.get(start.getId());
                if (closedStage != null && !matched.contains(closedStage)) matched.add(closedStage);
            }
        }
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            StageBuilder encStage = stageCandidates.get(enc.getId());
            if (encStage != null && !matched.contains(encStage)) matched.add(encStage);
        }
        return matched;
    }

    private static boolean isSkippedStage(BlockStartNode start) {
        TagsAction tags = start.getAction(TagsAction.class);
        if (tags == null) return false;
        String stageStatus = tags.getTagValue(StageStatus.TAG_NAME);
        return stageStatus != null && (stageStatus.equals(StageStatus.getSkippedForConditional())
                || stageStatus.equals(StageStatus.getSkippedForFailure())
                || stageStatus.equals(StageStatus.getSkippedForUnstable()));
    }

    private static long getTimingMillis(FlowNode node) {
        TimingAction timing = node.getAction(TimingAction.class);
        return timing != null ? timing.getStartTime() : 0L;
    }

    private static IssueLevel classifyError(Throwable err) {
        if (err instanceof FlowInterruptedException) {
            Result result = ((FlowInterruptedException) err).getResult();
            if (Result.ABORTED.equals(result) || Result.NOT_BUILT.equals(result)) return IssueLevel.ABORTED;
            if (Result.UNSTABLE.equals(result)) return IssueLevel.UNSTABLE;
        }
        return IssueLevel.FAILED;
    }

    private static IssueLevel classifyWarning(Result result) {
        if (Result.FAILURE.equals(result)) return IssueLevel.FAILED;
        if (Result.ABORTED.equals(result) || Result.NOT_BUILT.equals(result)) return IssueLevel.ABORTED;
        return IssueLevel.UNSTABLE;
    }

    private static String extractErrorMessage(Throwable err) {
        if (err == null) return null;
        String msg = sanitizeErrorSummary(err.getMessage());
        return msg != null ? msg : sanitizeErrorSummary(err.getClass().getSimpleName());
    }

    enum IssueLevel {
        NONE(0), UNSTABLE(1), ABORTED(2), FAILED(3);
        final int priority;
        IssueLevel(int priority) { this.priority = priority; }
    }

    static final class BranchBuilder {
        final StageBuilder threadBuilder;
        final List<StageBuilder> childStages = new ArrayList<>();
        BranchBuilder(StageBuilder threadBuilder) { this.threadBuilder = threadBuilder; }
    }

    static final class StageBuilder {
        final BlockStartNode startNode;
        final String name;
        final boolean threadBranch;
        final List<BranchBuilder> branches = new ArrayList<>();
        IssueLevel issueLevel = IssueLevel.NONE;
        String errorSummary;
        String caughtErrorSummary;
        String nodeName;
        String description;
        long pauseMillis;
        long waitSinceMillis;
        String waitReason;
        String waitTarget;
        boolean waiting;

        StageBuilder(BlockStartNode startNode, String name, boolean threadBranch) {
            this.startNode = startNode;
            this.name = name;
            this.threadBranch = threadBranch;
        }

        void recordIssue(IssueLevel level, String summary) {
            if (level.priority > this.issueLevel.priority) {
                this.issueLevel = level;
                this.errorSummary = summary;
            } else if (level.priority == this.issueLevel.priority && this.errorSummary == null && summary != null) {
                this.errorSummary = summary;
            }
        }

        void recordCaughtErrorSummary(String summary) {
            if (this.caughtErrorSummary == null && summary != null) {
                this.caughtErrorSummary = summary;
            }
        }

        void recordWait(long ms, String reason, String target, boolean active) {
            recordWait(ms, reason, target, active, 0L);
        }

        void recordWait(long ms, String reason, String target, boolean active, long startMillis) {
            if (ms > 0L) {
                this.pauseMillis += ms;
            }
            if (active) {
                this.waiting = true;
                if (startMillis > 0L && (this.waitSinceMillis <= 0L || startMillis < this.waitSinceMillis)) {
                    this.waitSinceMillis = startMillis;
                }
            }
            if (this.waitReason == null || active || "lock".equals(reason)) {
                if (reason != null) {
                    this.waitReason = reason;
                }
                if (target != null) {
                    this.waitTarget = target;
                }
            } else if (this.waitTarget == null && target != null) {
                this.waitTarget = target;
            }
        }

        String resolveErrorSummary() {
            if (this.errorSummary != null) {
                return this.errorSummary;
            }
            return this.issueLevel != IssueLevel.NONE ? this.caughtErrorSummary : null;
        }
    }
}
