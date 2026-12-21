package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * Response DTO for {@code GET api/stage-log}.
 */
public class StageLogDto {

    private String jobFullName;
    private int buildNumber;
    private String nodeId;
    private String stageName;
    private boolean truncated;
    private long nextByte;
    private boolean reset;
    private boolean hasMore;
    private List<String> lines = new ArrayList<>();
    private List<StageLogSegmentDto> segments = new ArrayList<>();

    public StageLogDto() {
    }

    public StageLogDto(
            String jobFullName,
            int buildNumber,
            String nodeId,
            String stageName,
            boolean truncated,
            List<String> lines) {
        this(jobFullName, buildNumber, nodeId, stageName, truncated, lines, null);
    }

    public StageLogDto(
            String jobFullName,
            int buildNumber,
            String nodeId,
            String stageName,
            boolean truncated,
            List<String> lines,
            List<StageLogSegmentDto> segments) {
        this.jobFullName = jobFullName;
        this.buildNumber = buildNumber;
        this.nodeId = nodeId;
        this.stageName = stageName;
        this.truncated = truncated;
        setLines(lines);
        setSegments(segments);
    }

    public String getJobFullName() { return jobFullName; }
    public void setJobFullName(String jobFullName) { this.jobFullName = jobFullName; }

    public int getBuildNumber() { return buildNumber; }
    public void setBuildNumber(int buildNumber) { this.buildNumber = buildNumber; }

    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }

    public String getStageName() { return stageName; }
    public void setStageName(String stageName) { this.stageName = stageName; }

    public boolean isTruncated() { return truncated; }
    public void setTruncated(boolean truncated) { this.truncated = truncated; }

    public long getNextByte() { return nextByte; }
    public void setNextByte(long nextByte) { this.nextByte = Math.max(0L, nextByte); }

    public boolean isReset() { return reset; }
    public void setReset(boolean reset) { this.reset = reset; }

    public boolean isHasMore() { return hasMore; }
    public void setHasMore(boolean hasMore) { this.hasMore = hasMore; }

    public List<String> getLines() { return Collections.unmodifiableList(lines); }
    public void setLines(List<String> lines) {
        if (!this.segments.isEmpty()) {
            this.lines = new ArrayList<>();
            return;
        }
        this.lines = lines != null ? new ArrayList<>(lines) : new ArrayList<>();
    }

    public List<StageLogSegmentDto> getSegments() { return Collections.unmodifiableList(segments); }
    public void setSegments(List<StageLogSegmentDto> segments) {
        this.segments = segments != null ? new ArrayList<>(segments) : new ArrayList<>();
        if (!this.segments.isEmpty()) {
            this.lines = new ArrayList<>();
        }
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("jobFullName", jobFullName != null ? jobFullName : JSONNull.getInstance());
        obj.put("buildNumber", buildNumber);
        obj.put("nodeId", nodeId != null ? nodeId : JSONNull.getInstance());
        obj.put("stageName", stageName != null ? stageName : JSONNull.getInstance());
        obj.put("truncated", truncated);
        obj.put("nextByte", nextByte);
        obj.put("reset", reset);
        obj.put("hasMore", hasMore);
        JSONArray linesArray = new JSONArray();
        if (segments.isEmpty()) {
            linesArray.addAll(lines);
        }
        obj.put("lines", linesArray);
        JSONArray segmentsArray = new JSONArray();
        for (StageLogSegmentDto seg : segments) {
            segmentsArray.add(seg.toJson());
        }
        obj.put("segments", segmentsArray);
        return obj;
    }
}
