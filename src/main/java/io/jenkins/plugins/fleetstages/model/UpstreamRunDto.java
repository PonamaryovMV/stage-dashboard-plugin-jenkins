package io.jenkins.plugins.fleetstages.model;

import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing an upstream {@code Cause.UpstreamCause} execution rendered before {@code Start}.
 */
public class UpstreamRunDto {

    private String jobFullName;
    private String displayName;
    private int buildNumber;
    private String buildDisplayName;
    private String buildUrl;
    private String status;
    private long durationMillis;
    private boolean restricted;

    public UpstreamRunDto() {
    }

    public UpstreamRunDto(
            String jobFullName,
            String displayName,
            int buildNumber,
            String buildDisplayName,
            String buildUrl,
            String status,
            long durationMillis,
            boolean restricted) {
        this.jobFullName = jobFullName;
        this.displayName = displayName;
        this.buildNumber = buildNumber;
        this.buildDisplayName = buildDisplayName;
        this.buildUrl = buildUrl;
        this.status = status;
        this.durationMillis = durationMillis;
        this.restricted = restricted;
    }

    public static UpstreamRunDto restrictedDto() {
        return new UpstreamRunDto(null, "Restricted", 0, null, null, "UNKNOWN", 0L, true);
    }

    public String getJobFullName() { return jobFullName; }
    public void setJobFullName(String jobFullName) { this.jobFullName = jobFullName; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public int getBuildNumber() { return buildNumber; }
    public void setBuildNumber(int buildNumber) { this.buildNumber = buildNumber; }

    public String getBuildDisplayName() { return buildDisplayName; }
    public void setBuildDisplayName(String buildDisplayName) { this.buildDisplayName = buildDisplayName; }

    public String getBuildUrl() { return buildUrl; }
    public void setBuildUrl(String buildUrl) { this.buildUrl = buildUrl; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public long getDurationMillis() { return durationMillis; }
    public void setDurationMillis(long durationMillis) { this.durationMillis = durationMillis; }

    public boolean isRestricted() { return restricted; }
    public void setRestricted(boolean restricted) { this.restricted = restricted; }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("jobFullName", jobFullName != null ? jobFullName : JSONNull.getInstance());
        obj.put("displayName", displayName != null ? displayName : JSONNull.getInstance());
        obj.put("buildNumber", buildNumber);
        obj.put("buildDisplayName", buildDisplayName != null ? buildDisplayName : JSONNull.getInstance());
        obj.put("buildUrl", buildUrl != null ? buildUrl : JSONNull.getInstance());
        obj.put("status", status != null ? status : JSONNull.getInstance());
        obj.put("durationMillis", durationMillis);
        obj.put("restricted", restricted);
        return obj;
    }
}
