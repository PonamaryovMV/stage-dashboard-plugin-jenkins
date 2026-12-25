package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing a single pipeline stage node in the Subway SVG graph.
 */
public class StageNodeDto {

    private String nodeId;
    private String name;
    private String status;
    private long startTimeMillis;
    private long durationMillis;
    private String iconHint;
    private String errorSummary;
    private String nodeName;
    private List<DownstreamRunDto> downstream = new ArrayList<>();
    private List<ParallelBranchDto> parallelBranches = new ArrayList<>();
    private int overflowCount;
    private FleetStageNoteAction note;
    private String description;
    private long pauseMillis;
    private long waitSinceMillis;
    private String waitReason;
    private String waitTarget;
    private boolean waiting;

    public StageNodeDto() {
    }

    public StageNodeDto(
            String nodeId,
            String name,
            String status,
            long durationMillis,
            String iconHint,
            String errorSummary,
            List<DownstreamRunDto> downstream,
            int overflowCount) {
        this(nodeId, name, status, durationMillis, iconHint, errorSummary, downstream, null, overflowCount, null);
    }

    public StageNodeDto(
            String nodeId,
            String name,
            String status,
            long durationMillis,
            String iconHint,
            String errorSummary,
            List<DownstreamRunDto> downstream,
            List<ParallelBranchDto> parallelBranches,
            int overflowCount) {
        this(nodeId, name, status, durationMillis, iconHint, errorSummary,
                downstream, parallelBranches, overflowCount, null);
    }

    public StageNodeDto(
            String nodeId,
            String name,
            String status,
            long durationMillis,
            String iconHint,
            String errorSummary,
            List<DownstreamRunDto> downstream,
            List<ParallelBranchDto> parallelBranches,
            int overflowCount,
            String nodeName) {
        this.nodeId = nodeId;
        this.name = name;
        this.status = status;
        this.durationMillis = durationMillis;
        this.iconHint = iconHint;
        this.errorSummary = errorSummary;
        setDownstream(downstream);
        setParallelBranches(parallelBranches);
        this.overflowCount = Math.max(0, overflowCount);
        this.nodeName = nodeName;
    }

    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public long getStartTimeMillis() { return startTimeMillis; }
    public void setStartTimeMillis(long startTimeMillis) { this.startTimeMillis = Math.max(0L, startTimeMillis); }

    public long getDurationMillis() { return durationMillis; }
    public void setDurationMillis(long durationMillis) { this.durationMillis = durationMillis; }

    public String getIconHint() { return iconHint; }
    public void setIconHint(String iconHint) { this.iconHint = iconHint; }

    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }

    public String getNodeName() { return nodeName; }
    public void setNodeName(String nodeName) { this.nodeName = nodeName; }

    public List<DownstreamRunDto> getDownstream() {
        return Collections.unmodifiableList(downstream);
    }

    public void setDownstream(List<DownstreamRunDto> downstream) {
        this.downstream = downstream != null ? new ArrayList<>(downstream) : new ArrayList<>();
    }

    public List<ParallelBranchDto> getParallelBranches() {
        return Collections.unmodifiableList(parallelBranches);
    }

    public void setParallelBranches(List<ParallelBranchDto> parallelBranches) {
        this.parallelBranches = parallelBranches != null
                ? new ArrayList<>(parallelBranches)
                : new ArrayList<>();
    }

    public int getOverflowCount() { return overflowCount; }
    public void setOverflowCount(int overflowCount) { this.overflowCount = Math.max(0, overflowCount); }

    public FleetStageNoteAction getNote() { return note; }
    public void setNote(FleetStageNoteAction note) { this.note = note; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public long getPauseMillis() { return pauseMillis; }
    public void setPauseMillis(long pauseMillis) { this.pauseMillis = Math.max(0L, pauseMillis); }

    public long getWaitSinceMillis() { return waitSinceMillis; }
    public void setWaitSinceMillis(long waitSinceMillis) { this.waitSinceMillis = Math.max(0L, waitSinceMillis); }

    public String getWaitReason() { return waitReason; }
    public void setWaitReason(String waitReason) { this.waitReason = waitReason; }

    public String getWaitTarget() { return waitTarget; }
    public void setWaitTarget(String waitTarget) { this.waitTarget = waitTarget; }

    public boolean isWaiting() { return waiting; }
    public void setWaiting(boolean waiting) { this.waiting = waiting; }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("nodeId", nodeId != null ? nodeId : JSONNull.getInstance());
        obj.put("name", name != null ? name : JSONNull.getInstance());
        obj.put("status", status != null ? status : JSONNull.getInstance());
        obj.put("startTimeMillis", startTimeMillis);
        obj.put("durationMillis", durationMillis);
        obj.put("iconHint", iconHint != null ? iconHint : "default");
        obj.put("errorSummary", errorSummary != null ? errorSummary : JSONNull.getInstance());
        obj.put("nodeName", nodeName != null ? nodeName : JSONNull.getInstance());
        JSONArray downstreamArray = new JSONArray();
        for (DownstreamRunDto child : downstream) {
            downstreamArray.add(child.toJson());
        }
        obj.put("downstream", downstreamArray);
        JSONArray branchesArray = new JSONArray();
        for (ParallelBranchDto branch : parallelBranches) {
            branchesArray.add(branch.toJson());
        }
        obj.put("parallelBranches", branchesArray);
        obj.put("overflowCount", overflowCount);
        obj.put("note", note != null ? note.toJson() : JSONNull.getInstance());
        obj.put("description", description != null ? description : JSONNull.getInstance());
        obj.put("pauseMillis", pauseMillis);
        obj.put("waitReason", waitReason != null ? waitReason : JSONNull.getInstance());
        obj.put("waitTarget", waitTarget != null ? waitTarget : JSONNull.getInstance());
        if (waiting) {
            obj.put("waiting", true);
            if (waitSinceMillis > 0L) {
                obj.put("waitSinceMillis", waitSinceMillis);
            }
        }
        return obj;
    }
}
