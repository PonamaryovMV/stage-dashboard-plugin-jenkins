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
    private List<String> lines = new ArrayList<>();

    public StageLogDto() {
    }

    public StageLogDto(
            String jobFullName,
            int buildNumber,
            String nodeId,
            String stageName,
            boolean truncated,
            List<String> lines) {
        this.jobFullName = jobFullName;
        this.buildNumber = buildNumber;
        this.nodeId = nodeId;
        this.stageName = stageName;
        this.truncated = truncated;
        setLines(lines);
    }

    public String getJobFullName() {
        return jobFullName;
    }

    public void setJobFullName(String jobFullName) {
        this.jobFullName = jobFullName;
    }

    public int getBuildNumber() {
        return buildNumber;
    }

    public void setBuildNumber(int buildNumber) {
        this.buildNumber = buildNumber;
    }

    public String getNodeId() {
        return nodeId;
    }

    public void setNodeId(String nodeId) {
        this.nodeId = nodeId;
    }

    public String getStageName() {
        return stageName;
    }

    public void setStageName(String stageName) {
        this.stageName = stageName;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public void setTruncated(boolean truncated) {
        this.truncated = truncated;
    }

    public List<String> getLines() {
        return Collections.unmodifiableList(lines);
    }

    public void setLines(List<String> lines) {
        this.lines = lines != null ? new ArrayList<>(lines) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("jobFullName", jobFullName != null ? jobFullName : JSONNull.getInstance());
        obj.put("buildNumber", buildNumber);
        obj.put("nodeId", nodeId != null ? nodeId : JSONNull.getInstance());
        obj.put("stageName", stageName != null ? stageName : JSONNull.getInstance());
        obj.put("truncated", truncated);
        JSONArray linesArray = new JSONArray();
        linesArray.addAll(lines);
        obj.put("lines", linesArray);
        return obj;
    }
}
