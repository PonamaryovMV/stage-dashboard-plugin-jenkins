package io.jenkins.plugins.fleetstages.service;

import hudson.console.AnnotatedLargeText;
import io.jenkins.plugins.fleetstages.model.StageLogDto;
import io.jenkins.plugins.fleetstages.model.StageLogSegmentDto;
import io.jenkins.plugins.fleetstages.service.StageLogSegmentSupport.TrimResult;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jenkinsci.plugins.workflow.actions.ErrorAction;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.actions.LogAction;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graphanalysis.ForkScanner;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Lazily reads step-segmented and unified trailing console logs belonging to a pipeline {@link FlowNode} stage.
 */
public final class StageLogService {

    public static final int DEFAULT_MAX_BYTES = 32_768;
    public static final int FULL_MAX_BYTES = 1_048_576;
    private static final Logger LOGGER = Logger.getLogger(StageLogService.class.getName());

    private StageLogService() {
    }

    public static StageLogDto getStageLog(WorkflowRun run, String nodeId) {
        return getStageLog(run, nodeId, DEFAULT_MAX_BYTES);
    }

    /**
     * Reads up to {@code maxBytes} trailing plain-text log lines and chronological {@link StageLogSegmentDto}
     * segments for {@code nodeId} and its enclosed steps.
     */
    public static StageLogDto getStageLog(WorkflowRun run, String nodeId, int maxBytes) {
        if (run == null || run.getParent() == null) {
            return new StageLogDto("", 0, nodeId, null, false, Collections.emptyList(), Collections.emptyList());
        }
        String jobFullName = run.getParent().getFullName();
        int buildNumber = run.getNumber();
        int effectiveMaxBytes = Math.max(1, maxBytes);

        FlowExecution execution = run.getExecution();
        if (execution == null || nodeId == null || nodeId.isBlank()) {
            return new StageLogDto(
                    jobFullName, buildNumber, nodeId, null, false,
                    Collections.emptyList(), Collections.emptyList());
        }

        FlowNode targetNode = lookupNode(execution, nodeId);
        if (targetNode == null) {
            return new StageLogDto(
                    jobFullName, buildNumber, nodeId, null, false,
                    Collections.emptyList(), Collections.emptyList());
        }

        LabelAction label = targetNode.getAction(LabelAction.class);
        String stageName = label != null ? label.getDisplayName() : targetNode.getDisplayName();

        List<FlowNode> allNodes = scanTopologically(execution);
        Map<String, BlockEndNode> endNodesByStartId = indexEndNodes(allNodes);

        List<StageLogSegmentDto> rawSegmentsReversed = new ArrayList<>();
        boolean truncated = false;
        long now = System.currentTimeMillis();
        boolean runBuilding = run.isBuilding();
        int remainingBytes = effectiveMaxBytes;

        for (int i = allNodes.size() - 1; i >= 0; i--) {
            FlowNode node = allNodes.get(i);
            if (!nodeId.equals(node.getId()) && !isEnclosedBy(node, nodeId)) {
                continue;
            }
            LogAction logAction = node.getAction(LogAction.class);
            ErrorAction errAction = node.getAction(ErrorAction.class);
            WarningAction warnAction = node.getAction(WarningAction.class);
            if (logAction == null && (node instanceof BlockEndNode || (errAction == null && warnAction == null))) {
                continue;
            }

            List<String> stepLines;
            if (logAction != null) {
                if (remainingBytes <= 0) {
                    truncated = true;
                    break;
                }
                NodeReadResult result = readNodeLog(logAction.getLogText(), remainingBytes);
                if (result.truncated) {
                    truncated = true;
                }
                stepLines = result.lines;
                remainingBytes -= estimateLinesBytes(stepLines);
            } else {
                stepLines = syntheticMessageLines(errAction, warnAction);
            }

            boolean isTailRunning = runBuilding && i == allNodes.size() - 1;
            String command = StageLogSegmentSupport.extractCommand(node);
            String detail = StageLogSegmentSupport.extractDetail(node);
            String status = StageLogSegmentSupport.resolveStepStatus(node, endNodesByStartId, isTailRunning);
            long duration = StageLogSegmentSupport.computeStepDuration(
                    node, i, allNodes, endNodesByStartId, runBuilding, now);

            rawSegmentsReversed.add(new StageLogSegmentDto(
                    node.getId(), command, detail, status, duration, stepLines));
        }

        Collections.reverse(rawSegmentsReversed);
        TrimResult trimmed = StageLogSegmentSupport.trimSegmentsToBudget(
                rawSegmentsReversed, effectiveMaxBytes, truncated);
        return new StageLogDto(
                jobFullName, buildNumber, nodeId, stageName,
                trimmed.truncated, trimmed.lines, trimmed.segments);
    }

    private static int estimateLinesBytes(List<String> lines) {
        int bytes = 0;
        for (int i = 0; i < lines.size(); i++) {
            bytes += lines.get(i).getBytes(StandardCharsets.UTF_8).length + (i > 0 ? 1 : 0);
        }
        return bytes;
    }

    private static FlowNode lookupNode(FlowExecution execution, String nodeId) {
        try {
            return execution.getNode(nodeId);
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Failed to resolve FlowNode " + nodeId, ex);
            return null;
        }
    }

    private static List<FlowNode> scanTopologically(FlowExecution execution) {
        List<FlowNode> heads = execution.getCurrentHeads();
        if (heads == null || heads.isEmpty()) {
            return Collections.emptyList();
        }
        ForkScanner scanner = new ForkScanner();
        scanner.setup(heads);
        List<FlowNode> nodes = new ArrayList<>();
        while (scanner.hasNext()) {
            nodes.add(scanner.next());
        }
        Collections.reverse(nodes);
        return nodes;
    }

    private static Map<String, BlockEndNode> indexEndNodes(List<FlowNode> allNodes) {
        Map<String, BlockEndNode> map = new HashMap<>();
        for (FlowNode node : allNodes) {
            if (node instanceof BlockEndNode) {
                BlockEndNode end = (BlockEndNode) node;
                if (end.getStartNode() != null) {
                    map.put(end.getStartNode().getId(), end);
                }
            }
        }
        return map;
    }

    private static boolean isEnclosedBy(FlowNode node, String stageNodeId) {
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            if (stageNodeId.equals(enc.getId())) {
                return true;
            }
        }
        return false;
    }

    private static List<String> syntheticMessageLines(ErrorAction err, WarningAction warn) {
        if (err != null && err.getError() != null && err.getError().getMessage() != null) {
            String msg = err.getError().getMessage().trim();
            if (!msg.isEmpty()) {
                return List.of("ERROR: " + msg);
            }
        }
        if (warn != null && warn.getMessage() != null && !warn.getMessage().isBlank()) {
            return List.of("WARN: " + warn.getMessage().trim());
        }
        return Collections.emptyList();
    }

    private static NodeReadResult readNodeLog(AnnotatedLargeText<? extends FlowNode> logText, int maxBytes) {
        if (logText == null) {
            return new NodeReadResult(Collections.emptyList(), false);
        }
        long len = logText.length();
        if (len <= 0L) {
            return new NodeReadResult(Collections.emptyList(), false);
        }

        long window = Math.max(4096L, maxBytes * 4L);
        long startOffset = len > window ? len - window : 0L;
        boolean truncated = startOffset > 0L;

        StringWriter writer = new StringWriter();
        try {
            logText.writeLogTo(startOffset, writer);
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Failed to read stage log text", ex);
            return new NodeReadResult(Collections.emptyList(), truncated);
        }

        String text = writer.toString();
        if (truncated) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline >= 0 && firstNewline + 1 < text.length()) {
                text = text.substring(firstNewline + 1);
            }
        }
        return new NodeReadResult(splitLines(text), truncated);
    }

    private static List<String> splitLines(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        String[] raw = text.split("\\r?\\n");
        List<String> lines = new ArrayList<>(raw.length);
        for (String line : raw) {
            lines.add(line);
        }
        return lines;
    }

    private static final class NodeReadResult {
        private final List<String> lines;
        private final boolean truncated;

        private NodeReadResult(List<String> lines, boolean truncated) {
            this.lines = lines;
            this.truncated = truncated;
        }
    }
}
