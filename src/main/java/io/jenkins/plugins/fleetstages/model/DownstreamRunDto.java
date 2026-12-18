package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing a downstream {@code build job} execution attached to a parent stage.
 */
public class DownstreamRunDto {

    private String jobFullName;
    private String displayName;
    private int buildNumber;
    private String buildDisplayName;
    private String buildUrl;
    private String status;
    private long startTimeMillis;
    private long durationMillis;
    private boolean restricted;
    private List<StageNodeDto> stages = new ArrayList<>();

    public DownstreamRunDto() {
    }

    public DownstreamRunDto(
            String jobFullName,
            String displayName,
            int buildNumber,
            String buildUrl,
            String status,
            long durationMillis,
            boolean restricted,
            List<StageNodeDto> stages) {
        this.jobFullName = jobFullName;
        this.displayName = displayName;
        this.buildNumber = buildNumber;
        this.buildUrl = buildUrl;
        this.status = status;
        this.durationMillis = durationMillis;
        this.restricted = restricted;
        setStages(stages);
    }

    public String getJobFullName() {
        return jobFullName;
    }

    public void setJobFullName(String jobFullName) {
        this.jobFullName = jobFullName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public int getBuildNumber() {
        return buildNumber;
    }

    public void setBuildNumber(int buildNumber) {
        this.buildNumber = buildNumber;
    }

    public String getBuildDisplayName() {
        return buildDisplayName;
    }

    public void setBuildDisplayName(String buildDisplayName) {
        this.buildDisplayName = buildDisplayName;
    }

    public String getBuildUrl() {
        return buildUrl;
    }

    public void setBuildUrl(String buildUrl) {
        this.buildUrl = buildUrl;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public long getStartTimeMillis() {
        return startTimeMillis;
    }

    public void setStartTimeMillis(long startTimeMillis) {
        this.startTimeMillis = Math.max(0L, startTimeMillis);
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public void setDurationMillis(long durationMillis) {
        this.durationMillis = durationMillis;
    }

    public boolean isRestricted() {
        return restricted;
    }

    public void setRestricted(boolean restricted) {
        this.restricted = restricted;
    }

    public List<StageNodeDto> getStages() {
        return Collections.unmodifiableList(stages);
    }

    public void setStages(List<StageNodeDto> stages) {
        this.stages = stages != null ? new ArrayList<>(stages) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("jobFullName", jobFullName != null ? jobFullName : JSONNull.getInstance());
        obj.put("displayName", displayName != null ? displayName : JSONNull.getInstance());
        obj.put("buildNumber", buildNumber);
        obj.put("buildDisplayName", buildDisplayName != null ? buildDisplayName : JSONNull.getInstance());
        obj.put("buildUrl", buildUrl != null ? buildUrl : JSONNull.getInstance());
        obj.put("status", status != null ? status : JSONNull.getInstance());
        obj.put("startTimeMillis", startTimeMillis);
        obj.put("durationMillis", durationMillis);
        obj.put("restricted", restricted);
        JSONArray stagesArray = new JSONArray();
        for (StageNodeDto stage : stages) {
            stagesArray.add(stage.toJson());
        }
        obj.put("stages", stagesArray);
        return obj;
    }
}
