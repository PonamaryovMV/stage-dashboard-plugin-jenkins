package io.jenkins.plugins.fleetstages.service;

import hudson.console.AnnotatedLargeText;
import io.jenkins.plugins.fleetstages.model.StageLogDto;
import io.jenkins.plugins.fleetstages.model.StageLogSegmentDto;
import io.jenkins.plugins.fleetstages.service.StageLogSegmentSupport.TrimResult;
import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    public static final int DEFAULT_MAX_BYTES = 131_072;
    public static final int FULL_MAX_BYTES = 2_097_152;
    public static final int MAX_LINE_CHARS = 8_192;
    private static final Logger LOGGER = Logger.getLogger(StageLogService.class.getName());

    private StageLogService() {
    }

    public static StageLogDto getStageLog(WorkflowRun run, String nodeId) {
        return getStageLog(run, nodeId, DEFAULT_MAX_BYTES);
    }

    public static StageLogDto getStageLog(WorkflowRun run, String nodeId, int maxBytes) {
        return getStageLog(run, nodeId, maxBytes, null);
    }

    /**
     * Reads trailing or incremental (when {@code startByte} is non-null and non-negative) stage log lines
     * and chronological {@link StageLogSegmentDto} segments for {@code nodeId} and its enclosed steps.
     */
    public static StageLogDto getStageLog(WorkflowRun run, String nodeId, int maxBytes, Long startByte) {
        return getStageLog(run, nodeId, maxBytes, startByte, null);
    }

    /**
     * Reads trailing or incremental (via per-node {@code cursors} or {@code startByte} fallback)
     * stage log segments for {@code nodeId} and its enclosed steps.
     */
    public static StageLogDto getStageLog(
            WorkflowRun run, String nodeId, int maxBytes, Long startByte, String cursors) {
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
        Set<String> activeHeadIds = collectActiveHeadIds(execution);
        Map<String, BlockEndNode> endNodesByStartId = indexEndNodes(allNodes);
        Map<String, List<FlowNode>> childrenById = StageLogSegmentSupport.buildChildrenById(allNodes);
        long totalBytes = computeStageLogBytes(allNodes, nodeId);

        Map<String, CursorEntry> parsedCursors = parseCursors(cursors);
        if (!parsedCursors.isEmpty()) {
            return readIncrementalWithCursors(
                    run, jobFullName, buildNumber, nodeId, stageName,
                    allNodes, activeHeadIds, endNodesByStartId, childrenById,
                    parsedCursors, effectiveMaxBytes, totalBytes);
        }

        if (startByte != null && startByte >= 0L) {
            if (startByte == totalBytes) {
                StageLogDto empty = new StageLogDto(
                        jobFullName, buildNumber, nodeId, stageName, false,
                        Collections.emptyList(), Collections.emptyList());
                empty.setNextByte(totalBytes);
                return empty;
            }
            if (startByte < totalBytes && (totalBytes - startByte) <= effectiveMaxBytes) {
                return readIncremental(
                        run, jobFullName, buildNumber, nodeId, stageName,
                        allNodes, activeHeadIds, endNodesByStartId, childrenById, startByte, totalBytes);
            }
            // Log shrank/rolled over or delta exceeded budget: fall back to trailing fetch with reset=true
            StageLogDto resetDto = readTrailing(
                    run, jobFullName, buildNumber, nodeId, stageName,
                    allNodes, activeHeadIds, endNodesByStartId, childrenById, effectiveMaxBytes, totalBytes);
            resetDto.setReset(true);
            return resetDto;
        }

        return readTrailing(
                run, jobFullName, buildNumber, nodeId, stageName,
                allNodes, activeHeadIds, endNodesByStartId, childrenById, effectiveMaxBytes, totalBytes);
    }

    private static StageLogDto readTrailing(
            WorkflowRun run,
            String jobFullName,
            int buildNumber,
            String nodeId,
            String stageName,
            List<FlowNode> allNodes,
            Set<String> activeHeadIds,
            Map<String, BlockEndNode> endNodesByStartId,
            Map<String, List<FlowNode>> childrenById,
            int effectiveMaxBytes,
            long totalBytes) {
        List<StageLogSegmentDto> rawSegmentsReversed = new ArrayList<>();
        boolean truncated = false;
        long now = System.currentTimeMillis();
        boolean runBuilding = run.isBuilding();
        int remainingBytes = effectiveMaxBytes;

        for (int i = allNodes.size() - 1; i >= 0; i--) {
            FlowNode node = allNodes.get(i);
            if (node instanceof BlockEndNode || (!nodeId.equals(node.getId()) && !isEnclosedBy(node, nodeId))) {
                continue;
            }
            LogAction logAction = node.getAction(LogAction.class);
            ErrorAction errAction = node.getAction(ErrorAction.class);
            WarningAction warnAction = node.getAction(WarningAction.class);
            boolean isActiveHead = runBuilding && activeHeadIds.contains(node.getId());
            if (logAction == null && !isActiveHead && errAction == null && warnAction == null) {
                continue;
            }

            List<String> stepLines;
            long nodeByteLength = 0L;
            if (logAction != null) {
                if (remainingBytes <= 0) {
                    truncated = true;
                    break;
                }
                nodeByteLength = Math.max(0L, logAction.getLogText().length());
                NodeReadResult result = readNodeLog(logAction.getLogText(), remainingBytes);
                if (result.truncated) {
                    truncated = true;
                }
                stepLines = result.lines;
                remainingBytes -= estimateLinesBytes(stepLines);
            } else {
                stepLines = syntheticMessageLines(errAction, warnAction);
            }

            boolean isNodeRunning = isActiveHead
                    || (runBuilding && node instanceof BlockStartNode && !endNodesByStartId.containsKey(node.getId()));
            String command = StageLogSegmentSupport.extractCommand(node);
            String detail = StageLogSegmentSupport.extractDetail(node);
            String fullCommand = StageLogSegmentSupport.extractFullCommand(node, command);
            String status = StageLogSegmentSupport.resolveStepStatus(node, endNodesByStartId, isNodeRunning);
            long duration = StageLogSegmentSupport.computeStepDuration(
                    node, childrenById, endNodesByStartId, runBuilding, now);

            rawSegmentsReversed.add(new StageLogSegmentDto(
                    node.getId(), command, detail, fullCommand, status, duration, stepLines, nodeByteLength));
        }

        Collections.reverse(rawSegmentsReversed);
        TrimResult trimmed = StageLogSegmentSupport.trimSegmentsToBudget(
                rawSegmentsReversed, effectiveMaxBytes, truncated);
        StageLogDto dto = new StageLogDto(
                jobFullName, buildNumber, nodeId, stageName,
                trimmed.truncated, trimmed.lines, trimmed.segments);
        dto.setNextByte(totalBytes);
        dto.setHasMore(trimmed.truncated);
        return dto;
    }

    private static StageLogDto readIncremental(
            WorkflowRun run,
            String jobFullName,
            int buildNumber,
            String nodeId,
            String stageName,
            List<FlowNode> allNodes,
            Set<String> activeHeadIds,
            Map<String, BlockEndNode> endNodesByStartId,
            Map<String, List<FlowNode>> childrenById,
            long startByte,
            long totalBytes) {
        List<StageLogSegmentDto> deltaSegments = new ArrayList<>();
        List<String> deltaLines = new ArrayList<>();
        long now = System.currentTimeMillis();
        boolean runBuilding = run.isBuilding();
        long cursor = 0L;

        for (int i = 0; i < allNodes.size(); i++) {
            FlowNode node = allNodes.get(i);
            if (node instanceof BlockEndNode || (!nodeId.equals(node.getId()) && !isEnclosedBy(node, nodeId))) {
                continue;
            }
            LogAction logAction = node.getAction(LogAction.class);
            if (logAction == null) {
                continue;
            }
            long nodeLen = Math.max(0L, logAction.getLogText().length());
            long nodeEnd = cursor + nodeLen;
            if (nodeEnd <= startByte) {
                cursor = nodeEnd;
                continue;
            }
            long localStart = Math.max(0L, startByte - cursor);
            cursor = nodeEnd;

            List<String> stepLines = readNodeLogFromOffset(logAction.getLogText(), localStart);
            boolean isNodeRunning = runBuilding && (activeHeadIds.contains(node.getId())
                    || (node instanceof BlockStartNode && !endNodesByStartId.containsKey(node.getId())));
            String command = StageLogSegmentSupport.extractCommand(node);
            String detail = StageLogSegmentSupport.extractDetail(node);
            String fullCommand = StageLogSegmentSupport.extractFullCommand(node, command);
            String status = StageLogSegmentSupport.resolveStepStatus(node, endNodesByStartId, isNodeRunning);
            long duration = StageLogSegmentSupport.computeStepDuration(
                    node, childrenById, endNodesByStartId, runBuilding, now);

            deltaSegments.add(new StageLogSegmentDto(
                    node.getId(), command, detail, fullCommand, status, duration, stepLines, nodeLen));
            deltaLines.addAll(stepLines);
        }

        List<String> topLines = deltaSegments.isEmpty() ? deltaLines : Collections.emptyList();
        StageLogDto dto = new StageLogDto(
                jobFullName, buildNumber, nodeId, stageName,
                false, topLines, deltaSegments);
        dto.setNextByte(totalBytes);
        return dto;
    }

    private static StageLogDto readIncrementalWithCursors(
            WorkflowRun run,
            String jobFullName,
            int buildNumber,
            String nodeId,
            String stageName,
            List<FlowNode> allNodes,
            Set<String> activeHeadIds,
            Map<String, BlockEndNode> endNodesByStartId,
            Map<String, List<FlowNode>> childrenById,
            Map<String, CursorEntry> parsedCursors,
            int effectiveMaxBytes,
            long totalBytes) {
        List<StageLogSegmentDto> deltaSegments = new ArrayList<>();
        long now = System.currentTimeMillis();
        boolean runBuilding = run.isBuilding();
        long totalDeltaBytes = 0L;

        for (FlowNode node : allNodes) {
            if (node instanceof BlockEndNode || (!nodeId.equals(node.getId()) && !isEnclosedBy(node, nodeId))) {
                continue;
            }
            LogAction logAction = node.getAction(LogAction.class);
            ErrorAction errAction = node.getAction(ErrorAction.class);
            WarningAction warnAction = node.getAction(WarningAction.class);
            boolean isActiveHead = runBuilding && activeHeadIds.contains(node.getId());
            boolean isNodeRunning = isActiveHead
                    || (runBuilding && node instanceof BlockStartNode && !endNodesByStartId.containsKey(node.getId()));

            CursorEntry prev = parsedCursors.get(node.getId());
            if (logAction != null) {
                long nodeLen = Math.max(0L, logAction.getLogText().length());
                if (prev != null && prev.byteLen > nodeLen) {
                    StageLogDto resetDto = readTrailing(
                            run, jobFullName, buildNumber, nodeId, stageName,
                            allNodes, activeHeadIds, endNodesByStartId, childrenById, effectiveMaxBytes, totalBytes);
                    resetDto.setReset(true);
                    return resetDto;
                }
                long localStart = prev != null ? prev.byteLen : 0L;
                if (nodeLen > localStart) {
                    totalDeltaBytes += (nodeLen - localStart);
                    if (totalDeltaBytes > effectiveMaxBytes) {
                        StageLogDto resetDto = readTrailing(
                                run, jobFullName, buildNumber, nodeId, stageName,
                                allNodes, activeHeadIds, endNodesByStartId, childrenById, effectiveMaxBytes, totalBytes);
                        resetDto.setReset(true);
                        return resetDto;
                    }
                    List<String> stepLines = readNodeLogFromOffset(logAction.getLogText(), localStart);
                    deltaSegments.add(buildSegment(
                            node, stepLines, nodeLen, isNodeRunning, endNodesByStartId, childrenById, runBuilding, now));
                } else {
                    String status = StageLogSegmentSupport.resolveStepStatus(node, endNodesByStartId, isNodeRunning);
                    if ((prev != null && prev.wasRunning && !"RUNNING".equals(status))
                            || (prev == null && isActiveHead)) {
                        deltaSegments.add(buildSegment(
                                node, Collections.emptyList(), nodeLen, isNodeRunning,
                                endNodesByStartId, childrenById, runBuilding, now));
                    }
                }
            } else {
                if (!isActiveHead && errAction == null && warnAction == null) {
                    continue;
                }
                String status = StageLogSegmentSupport.resolveStepStatus(node, endNodesByStartId, isNodeRunning);
                if (prev == null) {
                    List<String> stepLines = isActiveHead
                            ? Collections.emptyList()
                            : syntheticMessageLines(errAction, warnAction);
                    deltaSegments.add(buildSegment(
                            node, stepLines, 0L, isNodeRunning, endNodesByStartId, childrenById, runBuilding, now));
                } else if (prev.wasRunning && !"RUNNING".equals(status)) {
                    List<String> stepLines = syntheticMessageLines(errAction, warnAction);
                    deltaSegments.add(buildSegment(
                            node, stepLines, 0L, isNodeRunning, endNodesByStartId, childrenById, runBuilding, now));
                }
            }
        }

        StageLogDto dto = new StageLogDto(
                jobFullName, buildNumber, nodeId, stageName,
                false, Collections.emptyList(), deltaSegments);
        dto.setNextByte(totalBytes);
        return dto;
    }

    private static StageLogSegmentDto buildSegment(
            FlowNode node,
            List<String> stepLines,
            long byteLength,
            boolean isNodeRunning,
            Map<String, BlockEndNode> endNodesByStartId,
            Map<String, List<FlowNode>> childrenById,
            boolean runBuilding,
            long now) {
        String command = StageLogSegmentSupport.extractCommand(node);
        String detail = StageLogSegmentSupport.extractDetail(node);
        String fullCommand = StageLogSegmentSupport.extractFullCommand(node, command);
        String status = StageLogSegmentSupport.resolveStepStatus(node, endNodesByStartId, isNodeRunning);
        long duration = StageLogSegmentSupport.computeStepDuration(
                node, childrenById, endNodesByStartId, runBuilding, now);
        return new StageLogSegmentDto(
                node.getId(), command, detail, fullCommand, status, duration, stepLines, byteLength);
    }

    /**
     * Resolves the stage display name for {@code nodeId}, or {@code null} if not found.
     */
    public static String getStageName(WorkflowRun run, String nodeId) {
        if (run == null || nodeId == null || nodeId.isBlank()) {
            return null;
        }
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return null;
        }
        FlowNode targetNode = lookupNode(execution, nodeId);
        if (targetNode == null) {
            return null;
        }
        LabelAction label = targetNode.getAction(LabelAction.class);
        return label != null ? label.getDisplayName() : targetNode.getDisplayName();
    }

    /**
     * Streams the full raw plain-text log of {@code nodeId} and its enclosed steps to {@code out}.
     */
    public static void writeStageLogRaw(WorkflowRun run, String nodeId, Writer out) throws IOException {
        if (run == null || out == null || nodeId == null || nodeId.isBlank()) {
            return;
        }
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return;
        }
        List<FlowNode> allNodes = scanTopologically(execution);
        for (FlowNode node : allNodes) {
            if (!nodeId.equals(node.getId()) && !isEnclosedBy(node, nodeId)) {
                continue;
            }
            LogAction logAction = node.getAction(LogAction.class);
            if (logAction != null) {
                AnnotatedLargeText<?> logText = logAction.getLogText();
                long pos = 0L;
                while (true) {
                    long next = logText.writeLogTo(pos, out);
                    if (next <= pos) {
                        break;
                    }
                    pos = next;
                }
            } else if (!(node instanceof BlockEndNode)) {
                List<String> synthetic = syntheticMessageLines(
                        node.getAction(ErrorAction.class),
                        node.getAction(WarningAction.class));
                for (String line : synthetic) {
                    out.write(line);
                    out.write('\n');
                }
            }
        }
    }

    private static long computeStageLogBytes(List<FlowNode> allNodes, String nodeId) {
        long total = 0L;
        for (FlowNode node : allNodes) {
            if (!nodeId.equals(node.getId()) && !isEnclosedBy(node, nodeId)) {
                continue;
            }
            LogAction logAction = node.getAction(LogAction.class);
            if (logAction != null) {
                total += Math.max(0L, logAction.getLogText().length());
            }
        }
        return total;
    }

    private static int estimateLinesBytes(List<String> lines) {
        int bytes = 0;
        for (int i = 0; i < lines.size(); i++) {
            bytes += StageLogSegmentSupport.utf8ByteLength(lines.get(i)) + (i > 0 ? 1 : 0);
        }
        return bytes;
    }

    private static Set<String> collectActiveHeadIds(FlowExecution execution) {
        List<FlowNode> heads = execution.getCurrentHeads();
        if (heads == null || heads.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> ids = new HashSet<>(heads.size() * 2);
        for (FlowNode head : heads) {
            if (head != null) {
                ids.add(head.getId());
            }
        }
        return ids;
    }

    private static Map<String, CursorEntry> parseCursors(String cursors) {
        if (cursors == null || cursors.isBlank()) {
            return Collections.emptyMap();
        }
        Map<String, CursorEntry> map = new HashMap<>();
        int len = cursors.length();
        int start = 0;
        while (start < len) {
            int comma = cursors.indexOf(',', start);
            int end = comma >= 0 ? comma : len;
            String token = cursors.substring(start, end).trim();
            if (!token.isEmpty()) {
                int firstColon = token.indexOf(':');
                if (firstColon > 0 && firstColon + 1 < token.length()) {
                    String stepId = token.substring(0, firstColon).trim();
                    int secondColon = token.indexOf(':', firstColon + 1);
                    String lenPart = (secondColon >= 0
                            ? token.substring(firstColon + 1, secondColon)
                            : token.substring(firstColon + 1)).trim();
                    boolean wasRunning = secondColon >= 0
                            && "R".equals(token.substring(secondColon + 1).trim());
                    try {
                        long byteLen = Long.parseLong(lenPart);
                        if (!stepId.isEmpty() && byteLen >= 0L) {
                            map.put(stepId, new CursorEntry(byteLen, wasRunning));
                        }
                    } catch (NumberFormatException ignored) {
                        // Skip malformed cursor entry
                    }
                }
            }
            if (comma < 0) {
                break;
            }
            start = comma + 1;
        }
        return map;
    }

    private static final class CursorEntry {
        private final long byteLen;
        private final boolean wasRunning;

        private CursorEntry(long byteLen, boolean wasRunning) {
            this.byteLen = byteLen;
            this.wasRunning = wasRunning;
        }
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
        if (node instanceof BlockStartNode && !stageNodeId.equals(node.getId())) {
            LabelAction selfLabel = node.getAction(LabelAction.class);
            if (selfLabel != null && !StageNodeSupport.isSyntheticStage((BlockStartNode) node, selfLabel.getDisplayName())) {
                return false;
            }
        }
        for (BlockStartNode enc : node.getEnclosingBlocks()) {
            if (stageNodeId.equals(enc.getId())) {
                return true;
            }
            LabelAction encLabel = enc.getAction(LabelAction.class);
            if (encLabel != null && !StageNodeSupport.isSyntheticStage(enc, encLabel.getDisplayName())) {
                // Stop at inner stage / parallel branch boundaries so parent hubs show their own steps.
                return false;
            }
        }
        return false;
    }

    private static List<String> syntheticMessageLines(ErrorAction err, WarningAction warn) {
        Throwable errObj = err != null ? err.getError() : null;
        String errMsg = errObj != null ? errObj.getMessage() : null;
        if (errMsg != null) {
            String msg = errMsg.trim();
            if (!msg.isEmpty()) {
                return List.of("ERROR: " + msg);
            }
        }
        String warnMsg = warn != null ? warn.getMessage() : null;
        if (warnMsg != null && !warnMsg.isBlank()) {
            return List.of("WARN: " + warnMsg.trim());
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

        long window = Math.max(4096L, (long) maxBytes + 65_536L);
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

    private static List<String> readNodeLogFromOffset(AnnotatedLargeText<? extends FlowNode> logText, long startOffset) {
        if (logText == null || startOffset >= logText.length()) {
            return Collections.emptyList();
        }
        StringWriter writer = new StringWriter();
        try {
            logText.writeLogTo(startOffset, writer);
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Failed to read incremental stage log text", ex);
            return Collections.emptyList();
        }
        return splitLines(writer.toString());
    }

    private static List<String> splitLines(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> lines = new ArrayList<>();
        int len = text.length();
        int start = 0;
        while (start < len) {
            int nl = text.indexOf('\n', start);
            int end = nl >= 0 ? nl : len;
            if (end > start && text.charAt(end - 1) == '\r') {
                end--;
            }
            lines.add(capLineLength(text.substring(start, end)));
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        return lines;
    }

    static String capLineLength(String line) {
        if (line == null || line.length() <= MAX_LINE_CHARS) {
            return line;
        }
        return line.substring(0, MAX_LINE_CHARS) + "... [line truncated, " + line.length() + " chars]";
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
