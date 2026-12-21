package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing one chronological step segment inside a stage log drawer.
 */
public class StageLogSegmentDto {

    private String stepId;
    private String command;
    private String detail;
    private String fullCommand;
    private String status;
    private long durationMillis;
    private long byteLength;
    private List<String> lines = new ArrayList<>();

    public StageLogSegmentDto() {
    }

    public StageLogSegmentDto(
            String stepId,
            String command,
            String detail,
            String status,
            long durationMillis,
            List<String> lines) {
        this(stepId, command, detail, null, status, durationMillis, lines, 0L);
    }

    public StageLogSegmentDto(
            String stepId,
            String command,
            String detail,
            String fullCommand,
            String status,
            long durationMillis,
            List<String> lines) {
        this(stepId, command, detail, fullCommand, status, durationMillis, lines, 0L);
    }

    public StageLogSegmentDto(
            String stepId,
            String command,
            String detail,
            String fullCommand,
            String status,
            long durationMillis,
            List<String> lines,
            long byteLength) {
        this.stepId = stepId;
        this.command = command;
        this.detail = detail;
        this.fullCommand = fullCommand;
        this.status = status;
        this.durationMillis = Math.max(0L, durationMillis);
        this.byteLength = Math.max(0L, byteLength);
        setLines(lines);
    }

    public String getStepId() {
        return stepId;
    }

    public void setStepId(String stepId) {
        this.stepId = stepId;
    }

    public String getCommand() {
        return command;
    }

    public void setCommand(String command) {
        this.command = command;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public String getFullCommand() {
        return fullCommand;
    }

    public void setFullCommand(String fullCommand) {
        this.fullCommand = fullCommand;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public void setDurationMillis(long durationMillis) {
        this.durationMillis = Math.max(0L, durationMillis);
    }

    public long getByteLength() {
        return byteLength;
    }

    public void setByteLength(long byteLength) {
        this.byteLength = Math.max(0L, byteLength);
    }

    public List<String> getLines() {
        return Collections.unmodifiableList(lines);
    }

    public void setLines(List<String> lines) {
        this.lines = lines != null ? new ArrayList<>(lines) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("stepId", stepId != null ? stepId : JSONNull.getInstance());
        obj.put("command", command != null ? command : JSONNull.getInstance());
        obj.put("detail", detail != null ? detail : JSONNull.getInstance());
        obj.put("fullCommand", fullCommand != null ? fullCommand : JSONNull.getInstance());
        obj.put("status", status != null ? status : "SUCCESS");
        obj.put("durationMillis", durationMillis);
        obj.put("byteLength", byteLength);
        JSONArray linesArray = new JSONArray();
        linesArray.addAll(lines);
        obj.put("lines", linesArray);
        return obj;
    }
}
