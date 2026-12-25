package io.jenkins.plugins.fleetstages.service;

import hudson.model.Label;
import hudson.model.Queue;
import io.jenkins.plugins.fleetstages.service.StageNodeSupport.StageBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.actions.ArgumentsAction;
import org.jenkinsci.plugins.workflow.actions.WorkspaceAction;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.support.actions.PauseAction;

/**
 * Extracts agent executor queue and lock(...) wait intervals from {@link PauseAction}
 * on pipeline {@link FlowNode}s without adding external plugin dependencies (ADR-001).
 */
final class StageWaitExtractor {

    private static final int MAX_WAIT_TARGET_LEN = 48;
    private static final int MAX_WAIT_MESSAGE_LEN = 160;
    private static final Pattern QUEUE_LABEL_PATTERN =
            Pattern.compile("(?:on|node|label)\\s+[‘'\"]([^’'\"]+)[’'\"]", Pattern.CASE_INSENSITIVE);

    private StageWaitExtractor() {
    }

    static final class RunWaitInfo {
        long pauseMillis;
        long waitSinceMillis;
        String waitReason;
        String waitTarget;
        String waitMessage;
        boolean waiting;

        void record(long ms, String reason, String target, boolean active, long startMillis) {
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
    }

    static void applyStageWaits(
            List<FlowNode> nodes, Map<String, StageBuilder> allBuildersById, long now) {
        applyStageWaits(null, nodes, allBuildersById, Collections.emptyMap(), now);
    }

    static RunWaitInfo applyStageWaits(
            WorkflowRun run,
            List<FlowNode> nodes,
            Map<String, StageBuilder> allBuildersById,
            Map<String, BlockEndNode> endNodesByStartId,
            long now) {
        RunWaitInfo runWait = new RunWaitInfo();
        if (nodes != null && !nodes.isEmpty()) {
            for (FlowNode node : nodes) {
                List<PauseAction> pauses = node.getActions(PauseAction.class);
                if (pauses == null || pauses.isEmpty()) {
                    continue;
                }
                StageBuilder targetStage = allBuildersById != null
                        ? findInnermostStage(node, allBuildersById)
                        : null;
                for (PauseAction pa : pauses) {
                    if (pa == null) {
                        continue;
                    }
                    String reason = classifyCause(pa.getCause());
                    if (reason == null) {
                        continue;
                    }
                    boolean active = pa.isPaused();
                    long start = pa.getStartTime();
                    long end = pa.getEndTime();
                    long ms;
                    if (active) {
                        ms = start > 0L ? Math.max(0L, now - start) : 0L;
                    } else if (end > start && start > 0L) {
                        ms = end - start;
                    } else {
                        ms = Math.max(0L, pa.getPauseDuration());
                    }
                    String target = extractWaitTarget(node, reason);
                    if (targetStage != null) {
                        targetStage.recordWait(ms, reason, target, active, active ? start : 0L);
                    } else {
                        runWait.record(ms, reason, target, active, active ? start : 0L);
                    }
                }
            }
        }
        enrichFromQueue(run, nodes, allBuildersById, endNodesByStartId, runWait, now);
        return runWait;
    }

    private static void enrichFromQueue(
            WorkflowRun run,
            List<FlowNode> nodes,
            Map<String, StageBuilder> allBuildersById,
            Map<String, BlockEndNode> endNodesByStartId,
            RunWaitInfo runWait,
            long now) {
        if (run == null) {
            return;
        }
        if (!run.isBuilding()) {
            runWait.waiting = false;
            runWait.waitSinceMillis = 0L;
            return;
        }
        List<Queue.Item> items = findMatchingQueueItems(run);
        if (items.isEmpty()) {
            return;
        }
        Set<String> closedIds = endNodesByStartId != null ? endNodesByStartId.keySet() : Collections.emptySet();
        List<BlockStartNode> openNodeSteps = findOpenAllocateNodeSteps(nodes, closedIds);

        for (Queue.Item item : items) {
            String why = sanitizeText(item.getWhy(), MAX_WAIT_MESSAGE_LEN);
            String label = extractLabelFromWhy(why);
            if (label == null) {
                Label assigned = item.task.getAssignedLabel();
                if (assigned != null) {
                    label = sanitizeText(assigned.getExpression(), MAX_WAIT_TARGET_LEN);
                }
            }
            if (label == null && openNodeSteps.size() == 1) {
                label = extractStepLabel(openNodeSteps.get(0));
            }
            long since = item.getInQueueSince();
            long ms = since > 0L ? Math.max(0L, now - since) : 0L;

            StageBuilder targetStage = resolveStageForQueueItem(
                    label, openNodeSteps, allBuildersById, closedIds);
            if (targetStage != null) {
                if (!targetStage.waiting) {
                    targetStage.recordWait(ms, "agent", label, true, since);
                } else {
                    if (targetStage.waitTarget == null && label != null) {
                        targetStage.waitTarget = label;
                    }
                    if (targetStage.waitSinceMillis <= 0L && since > 0L) {
                        targetStage.waitSinceMillis = since;
                    }
                }
                continue;
            }

            if (runWait.waiting) {
                if (runWait.waitMessage == null && why != null) {
                    runWait.waitMessage = why;
                }
                if (runWait.waitTarget == null && label != null) {
                    runWait.waitTarget = label;
                }
                if (runWait.waitSinceMillis <= 0L && since > 0L) {
                    runWait.waitSinceMillis = since;
                }
            } else {
                runWait.record(ms, "agent", label, true, since);
                runWait.waitMessage = why;
            }
        }
    }

    private static List<BlockStartNode> findOpenAllocateNodeSteps(
            List<FlowNode> nodes, Set<String> closedIds) {
        if (nodes == null || nodes.isEmpty()) {
            return Collections.emptyList();
        }
        List<BlockStartNode> open = new ArrayList<>();
        for (int i = nodes.size() - 1; i >= 0; i--) {
            FlowNode node = nodes.get(i);
            if (!(node instanceof BlockStartNode) || closedIds.contains(node.getId())) {
                continue;
            }
            if (isAllocateNodeStep(node)) {
                open.add((BlockStartNode) node);
            }
        }
        return open;
    }

    private static boolean isAllocateNodeStep(FlowNode node) {
        Map<String, Object> args = ArgumentsAction.getFilteredArguments(node);
        if (args.containsKey("label")) {
            return true;
        }
        String disp = node.getDisplayName();
        return disp != null && disp.toLowerCase(Locale.ROOT).contains("allocate node");
    }

    private static StageBuilder resolveStageForQueueItem(
            String label,
            List<BlockStartNode> openNodeSteps,
            Map<String, StageBuilder> allBuildersById,
            Set<String> closedIds) {
        if (allBuildersById == null || allBuildersById.isEmpty()) {
            return null;
        }
        if (label != null) {
            for (BlockStartNode nodeStep : openNodeSteps) {
                String stepLabel = extractStepLabel(nodeStep);
                if (label.equals(stepLabel)) {
                    StageBuilder sb = findInnermostStage(nodeStep, allBuildersById);
                    if (sb != null) {
                        return sb;
                    }
                }
            }
        }
        for (BlockStartNode nodeStep : openNodeSteps) {
            StageBuilder sb = findInnermostStage(nodeStep, allBuildersById);
            if (sb != null) {
                return sb;
            }
        }
        StageBuilder lastOpen = null;
        for (StageBuilder sb : allBuildersById.values()) {
            if (!closedIds.contains(sb.startNode.getId())) {
                lastOpen = sb;
            }
        }
        return openNodeSteps.isEmpty() ? lastOpen : null;
    }

    private static String extractStepLabel(FlowNode node) {
        Map<String, Object> args = ArgumentsAction.getFilteredArguments(node);
        return sanitizeTarget(args.get("label"));
    }

    private static List<Queue.Item> findMatchingQueueItems(WorkflowRun run) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null || run == null || run.getParent() == null) {
            return Collections.emptyList();
        }
        WorkflowJob job = run.getParent();
        String buildMarker = "#" + run.getNumber();
        List<Queue.Item> exact = new ArrayList<>();
        List<Queue.Item> jobWide = new ArrayList<>();
        for (Queue.Item item : jenkins.getQueue().getItems()) {
            if (item == null || item.task == null || item.task instanceof WorkflowJob) {
                continue;
            }
            Queue.Task owner = item.task.getOwnerTask();
            if (!job.equals(owner)) {
                continue;
            }
            jobWide.add(item);
            String taskDisplay = item.task.getDisplayName();
            if (taskDisplay != null && taskDisplay.contains(buildMarker)) {
                exact.add(item);
            }
        }
        if (!exact.isEmpty()) {
            return exact;
        }
        return jobWide.size() == 1 ? jobWide : Collections.emptyList();
    }

    static String extractLabelFromWhy(String why) {
        if (why == null || why.isBlank()) {
            return null;
        }
        Matcher m = QUEUE_LABEL_PATTERN.matcher(why);
        if (m.find()) {
            return sanitizeText(m.group(1), MAX_WAIT_TARGET_LEN);
        }
        return null;
    }

    static String classifyCause(String cause) {
        if (cause == null || cause.isBlank()) {
            return null;
        }
        String lower = cause.toLowerCase(Locale.ROOT);
        if (lower.contains("lock")) {
            return "lock";
        }
        if (lower.contains("queue")
                || lower.contains("executor")
                || lower.contains("agent")
                || lower.contains("node")) {
            return "agent";
        }
        return null;
    }

    private static StageBuilder findInnermostStage(
            FlowNode node, Map<String, StageBuilder> allBuildersById) {
        StageBuilder direct = allBuildersById.get(node.getId());
        if (direct != null) {
            return direct;
        }
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            StageBuilder sb = allBuildersById.get(enc.getId());
            if (sb != null) {
                return sb;
            }
        }
        return null;
    }

    private static String extractWaitTarget(FlowNode node, String reason) {
        Map<String, Object> args = ArgumentsAction.getFilteredArguments(node);
        if (args != null && !args.isEmpty()) {
            if ("lock".equals(reason)) {
                String res = sanitizeTarget(args.get("resource"));
                if (res != null) {
                    return res;
                }
                String lbl = sanitizeTarget(args.get("label"));
                if (lbl != null) {
                    return lbl;
                }
            } else if ("agent".equals(reason)) {
                String lbl = sanitizeTarget(args.get("label"));
                if (lbl != null) {
                    return lbl;
                }
            }
        }
        if ("agent".equals(reason)) {
            WorkspaceAction ws = node.getAction(WorkspaceAction.class);
            if (ws != null) {
                return sanitizeTarget(ws.getNode());
            }
        }
        return null;
    }

    private static String sanitizeTarget(Object raw) {
        if (!(raw instanceof String)) {
            return null;
        }
        return sanitizeText((String) raw, MAX_WAIT_TARGET_LEN);
    }

    private static String sanitizeText(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > maxLen) {
            return cleaned.substring(0, maxLen - 1) + "…";
        }
        return cleaned;
    }
}
