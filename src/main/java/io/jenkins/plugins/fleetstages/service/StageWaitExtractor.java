package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.service.StageNodeSupport.StageBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jenkinsci.plugins.workflow.actions.ArgumentsAction;
import org.jenkinsci.plugins.workflow.actions.WorkspaceAction;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.support.actions.PauseAction;

/**
 * Extracts agent executor queue and lock(...) wait intervals from {@link PauseAction}
 * on pipeline {@link FlowNode}s without adding external plugin dependencies (ADR-001).
 */
final class StageWaitExtractor {

    private static final int MAX_WAIT_TARGET_LEN = 48;

    private StageWaitExtractor() {
    }

    static void applyStageWaits(
            List<FlowNode> nodes, Map<String, StageBuilder> allBuildersById, long now) {
        if (nodes == null || nodes.isEmpty() || allBuildersById == null || allBuildersById.isEmpty()) {
            return;
        }
        for (FlowNode node : nodes) {
            List<PauseAction> pauses = node.getActions(PauseAction.class);
            if (pauses == null || pauses.isEmpty()) {
                continue;
            }
            StageBuilder targetStage = findInnermostStage(node, allBuildersById);
            if (targetStage == null) {
                continue;
            }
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
                targetStage.recordWait(ms, reason, target, active);
            }
        }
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
        String cleaned = ((String) raw).replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > MAX_WAIT_TARGET_LEN) {
            return cleaned.substring(0, MAX_WAIT_TARGET_LEN - 1) + "…";
        }
        return cleaned;
    }
}
