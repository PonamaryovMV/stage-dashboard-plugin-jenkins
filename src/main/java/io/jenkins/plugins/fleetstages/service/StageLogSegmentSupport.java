package io.jenkins.plugins.fleetstages.service;

import hudson.model.Result;
import io.jenkins.plugins.fleetstages.model.StageLogSegmentDto;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jenkinsci.plugins.workflow.actions.ArgumentsAction;
import org.jenkinsci.plugins.workflow.actions.ErrorAction;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.actions.TimingAction;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graph.StepNode;
import org.jenkinsci.plugins.workflow.steps.FlowInterruptedException;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;

/**
 * Package-private helpers for extracting step-level {@link StageLogSegmentDto} metadata
 * and trimming log segments to a UTF-8 byte budget.
 */
final class StageLogSegmentSupport {

    private static final int MAX_DETAIL_LENGTH = 60;
    private static final int MAX_FULL_COMMAND_LENGTH = 16_384;

    private StageLogSegmentSupport() {
    }

    static String extractCommand(FlowNode node) {
        if (node instanceof StepNode) {
            StepDescriptor desc = ((StepNode) node).getDescriptor();
            String descFn = desc != null ? desc.getFunctionName() : null;
            if (descFn != null && !descFn.isBlank()) {
                return descFn;
            }
        }
        LabelAction label = node.getAction(LabelAction.class);
        String labelName = label != null ? label.getDisplayName() : null;
        if (labelName != null && !labelName.isBlank()) {
            return labelName;
        }
        String fn = node.getDisplayFunctionName();
        return (fn != null && !fn.isBlank()) ? fn : node.getDisplayName();
    }

    static String extractDetail(FlowNode node) {
        String args = ArgumentsAction.getStepArgumentsAsString(node);
        String cleaned = cleanSingleLine(args, MAX_DETAIL_LENGTH);
        if (cleaned != null) {
            return cleaned;
        }
        ErrorAction err = node.getAction(ErrorAction.class);
        if (err != null && err.getError() != null) {
            return cleanSingleLine(err.getError().getMessage(), MAX_DETAIL_LENGTH);
        }
        WarningAction warn = node.getAction(WarningAction.class);
        return warn != null ? cleanSingleLine(warn.getMessage(), MAX_DETAIL_LENGTH) : null;
    }

    static String extractFullCommand(FlowNode node, String command) {
        String args = ArgumentsAction.getStepArgumentsAsString(node);
        String trimmedArgs = args != null ? args.trim() : null;
        String baseCmd = (command != null && !command.isBlank()) ? command.trim() : null;
        String combined;
        if (trimmedArgs != null && !trimmedArgs.isEmpty()) {
            combined = baseCmd != null ? baseCmd + " " + trimmedArgs : trimmedArgs;
        } else {
            combined = baseCmd;
        }
        if (combined == null || combined.isEmpty()) {
            return null;
        }
        return combined.length() > MAX_FULL_COMMAND_LENGTH
                ? combined.substring(0, MAX_FULL_COMMAND_LENGTH - 3) + "..."
                : combined;
    }

    static String resolveStepStatus(
            FlowNode node, Map<String, BlockEndNode> endNodesByStartId, boolean isTailRunning) {
        ErrorAction err = node.getAction(ErrorAction.class);
        if (err != null) {
            Throwable t = err.getError();
            if (t instanceof FlowInterruptedException) {
                Result r = ((FlowInterruptedException) t).getResult();
                if (Result.ABORTED.equals(r) || Result.NOT_BUILT.equals(r)) return "ABORTED";
                if (Result.UNSTABLE.equals(r)) return "UNSTABLE";
            }
            return "FAILED";
        }
        WarningAction warn = node.getAction(WarningAction.class);
        if (warn != null) {
            Result r = warn.getResult();
            if (Result.FAILURE.equals(r)) return "FAILED";
            if (Result.ABORTED.equals(r) || Result.NOT_BUILT.equals(r)) return "ABORTED";
            return "UNSTABLE";
        }
        if (node instanceof BlockStartNode && !endNodesByStartId.containsKey(node.getId()) && isTailRunning) {
            return "RUNNING";
        }
        return isTailRunning ? "RUNNING" : "SUCCESS";
    }

    static long computeStepDuration(
            FlowNode node,
            int indexInAllNodes,
            List<FlowNode> allNodes,
            Map<String, BlockEndNode> endNodesByStartId,
            boolean runBuilding,
            long now) {
        long startMs = timingMillis(node);
        if (startMs <= 0L) {
            return 0L;
        }
        if (node instanceof BlockStartNode) {
            BlockEndNode end = endNodesByStartId.get(node.getId());
            if (end != null) {
                long endMs = timingMillis(end);
                return endMs >= startMs ? endMs - startMs : 0L;
            }
            return runBuilding ? Math.max(0L, now - startMs) : 0L;
        }
        for (int i = indexInAllNodes + 1; i < allNodes.size(); i++) {
            long nextMs = timingMillis(allNodes.get(i));
            if (nextMs >= startMs) {
                return nextMs - startMs;
            }
        }
        return runBuilding ? Math.max(0L, now - startMs) : 0L;
    }

    static TrimResult trimSegmentsToBudget(
            List<StageLogSegmentDto> rawSegments, int maxBytes, boolean alreadyTruncated) {
        if (rawSegments.isEmpty()) {
            return new TrimResult(Collections.emptyList(), Collections.emptyList(), alreadyTruncated);
        }
        List<StageLogSegmentDto> keptReversed = new ArrayList<>();
        int usedBytes = 0;
        boolean truncated = alreadyTruncated;

        for (int i = rawSegments.size() - 1; i >= 0; i--) {
            StageLogSegmentDto seg = rawSegments.get(i);
            List<String> segLines = seg.getLines();
            if (segLines.isEmpty()) {
                keptReversed.add(seg);
                continue;
            }
            List<String> segKeptReversed = new ArrayList<>();
            boolean hitBudget = false;
            for (int j = segLines.size() - 1; j >= 0; j--) {
                String line = segLines.get(j);
                byte[] lineBytes = line.getBytes(StandardCharsets.UTF_8);
                int sep = (usedBytes == 0 && segKeptReversed.isEmpty()) ? 0 : 1;
                if (usedBytes + sep + lineBytes.length <= maxBytes) {
                    segKeptReversed.add(line);
                    usedBytes += sep + lineBytes.length;
                } else {
                    if (usedBytes == 0 && segKeptReversed.isEmpty()) {
                        segKeptReversed.add(tailUtf8(lineBytes, maxBytes));
                        usedBytes = maxBytes;
                    }
                    truncated = true;
                    hitBudget = true;
                    break;
                }
            }
            if (!segKeptReversed.isEmpty()) {
                Collections.reverse(segKeptReversed);
                keptReversed.add(new StageLogSegmentDto(
                        seg.getStepId(), seg.getCommand(), seg.getDetail(), seg.getFullCommand(),
                        seg.getStatus(), seg.getDurationMillis(), segKeptReversed));
            }
            if (hitBudget) {
                break;
            }
        }

        Collections.reverse(keptReversed);
        List<String> flatLines = new ArrayList<>();
        for (StageLogSegmentDto seg : keptReversed) {
            flatLines.addAll(seg.getLines());
        }
        return new TrimResult(keptReversed, flatLines, truncated);
    }

    private static long timingMillis(FlowNode node) {
        TimingAction t = node.getAction(TimingAction.class);
        return t != null ? t.getStartTime() : 0L;
    }

    private static String cleanSingleLine(String raw, int maxLen) {
        if (raw == null) return null;
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) return null;
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen - 3) + "..." : cleaned;
    }

    private static String tailUtf8(byte[] bytes, int maxBytes) {
        int start = Math.max(0, bytes.length - maxBytes);
        while (start < bytes.length && (bytes[start] & 0xC0) == 0x80) {
            start++;
        }
        return new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
    }

    static final class TrimResult {
        final List<StageLogSegmentDto> segments;
        final List<String> lines;
        final boolean truncated;

        private TrimResult(List<StageLogSegmentDto> segments, List<String> lines, boolean truncated) {
            this.segments = segments;
            this.lines = lines;
            this.truncated = truncated;
        }
    }
}
