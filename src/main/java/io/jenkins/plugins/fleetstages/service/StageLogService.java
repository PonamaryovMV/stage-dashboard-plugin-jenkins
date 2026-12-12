package io.jenkins.plugins.fleetstages.service;

import hudson.console.AnnotatedLargeText;
import io.jenkins.plugins.fleetstages.model.StageLogDto;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.actions.LogAction;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graphanalysis.ForkScanner;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Lazily reads the tail of console logs belonging to a specific pipeline {@link FlowNode} stage.
 */
public final class StageLogService {

    public static final int DEFAULT_MAX_BYTES = 32_768;
    private static final Logger LOGGER = Logger.getLogger(StageLogService.class.getName());

    private StageLogService() {
    }

    public static StageLogDto getStageLog(WorkflowRun run, String nodeId) {
        return getStageLog(run, nodeId, DEFAULT_MAX_BYTES);
    }

    /**
     * Reads up to {@code maxBytes} trailing plain-text log lines for {@code nodeId} and its enclosed steps.
     */
    public static StageLogDto getStageLog(WorkflowRun run, String nodeId, int maxBytes) {
        if (run == null || run.getParent() == null) {
            return new StageLogDto("", 0, nodeId, null, false, Collections.emptyList());
        }
        String jobFullName = run.getParent().getFullName();
        int buildNumber = run.getNumber();
        int effectiveMaxBytes = Math.max(1, maxBytes);

        FlowExecution execution = run.getExecution();
        if (execution == null || nodeId == null || nodeId.isBlank()) {
            return new StageLogDto(jobFullName, buildNumber, nodeId, null, false, Collections.emptyList());
        }

        FlowNode targetNode = lookupNode(execution, nodeId);
        if (targetNode == null) {
            return new StageLogDto(jobFullName, buildNumber, nodeId, null, false, Collections.emptyList());
        }

        LabelAction label = targetNode.getAction(LabelAction.class);
        String stageName = label != null ? label.getDisplayName() : targetNode.getDisplayName();

        List<FlowNode> matchingNodes = collectStageLogNodes(execution, nodeId);
        List<String> allLines = new ArrayList<>();
        boolean truncated = false;

        for (FlowNode node : matchingNodes) {
            LogAction logAction = node.getAction(LogAction.class);
            if (logAction == null) {
                continue;
            }
            NodeReadResult result = readNodeLog(logAction.getLogText(), effectiveMaxBytes);
            if (result.truncated) {
                truncated = true;
            }
            allLines.addAll(result.lines);
        }

        TailResult tail = keepTailBytes(allLines, effectiveMaxBytes, truncated);
        return new StageLogDto(jobFullName, buildNumber, nodeId, stageName, tail.truncated, tail.lines);
    }

    private static FlowNode lookupNode(FlowExecution execution, String nodeId) {
        try {
            return execution.getNode(nodeId);
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Failed to resolve FlowNode " + nodeId, ex);
            return null;
        }
    }

    private static List<FlowNode> collectStageLogNodes(FlowExecution execution, String stageNodeId) {
        List<FlowNode> heads = execution.getCurrentHeads();
        if (heads == null || heads.isEmpty()) {
            return Collections.emptyList();
        }
        ForkScanner scanner = new ForkScanner();
        scanner.setup(heads);
        List<FlowNode> allNodes = new ArrayList<>();
        while (scanner.hasNext()) {
            allNodes.add(scanner.next());
        }
        Collections.reverse(allNodes);

        List<FlowNode> matched = new ArrayList<>();
        for (FlowNode node : allNodes) {
            if (stageNodeId.equals(node.getId()) || isEnclosedBy(node, stageNodeId)) {
                matched.add(node);
            }
        }
        return matched;
    }

    private static boolean isEnclosedBy(FlowNode node, String stageNodeId) {
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            if (stageNodeId.equals(enc.getId())) {
                return true;
            }
        }
        return false;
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

    private static TailResult keepTailBytes(List<String> allLines, int maxBytes, boolean alreadyTruncated) {
        if (allLines.isEmpty()) {
            return new TailResult(Collections.emptyList(), alreadyTruncated);
        }
        List<String> reversedTail = new ArrayList<>();
        int usedBytes = 0;
        boolean truncated = alreadyTruncated;

        for (int i = allLines.size() - 1; i >= 0; i--) {
            String line = allLines.get(i);
            byte[] lineBytes = line.getBytes(StandardCharsets.UTF_8);
            int separatorCost = reversedTail.isEmpty() ? 0 : 1;

            if (usedBytes + separatorCost + lineBytes.length <= maxBytes) {
                reversedTail.add(line);
                usedBytes += separatorCost + lineBytes.length;
            } else {
                if (reversedTail.isEmpty()) {
                    reversedTail.add(tailUtf8(lineBytes, maxBytes));
                }
                truncated = true;
                break;
            }
        }
        Collections.reverse(reversedTail);
        return new TailResult(reversedTail, truncated);
    }

    private static String tailUtf8(byte[] bytes, int maxBytes) {
        int start = Math.max(0, bytes.length - maxBytes);
        while (start < bytes.length && (bytes[start] & 0xC0) == 0x80) {
            start++;
        }
        return new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
    }

    private static final class NodeReadResult {
        private final List<String> lines;
        private final boolean truncated;

        private NodeReadResult(List<String> lines, boolean truncated) {
            this.lines = lines;
            this.truncated = truncated;
        }
    }

    private static final class TailResult {
        private final List<String> lines;
        private final boolean truncated;

        private TailResult(List<String> lines, boolean truncated) {
            this.lines = lines;
            this.truncated = truncated;
        }
    }
}
