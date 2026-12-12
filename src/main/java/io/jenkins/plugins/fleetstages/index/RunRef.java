package io.jenkins.plugins.fleetstages.index;

/**
 * Lightweight immutable reference to an indexed pipeline run.
 */
public final class RunRef {

    private final String key;
    private final String jobFullName;
    private final String appName;
    private final int buildNumber;
    private final long startTimeMillis;
    private final boolean building;
    private final String status;

    public RunRef(
            String key,
            String jobFullName,
            String appName,
            int buildNumber,
            long startTimeMillis,
            boolean building,
            String status) {
        this.key = key;
        this.jobFullName = jobFullName;
        this.appName = appName;
        this.buildNumber = buildNumber;
        this.startTimeMillis = startTimeMillis;
        this.building = building;
        this.status = status;
    }

    public String getKey() {
        return key;
    }

    public String getJobFullName() {
        return jobFullName;
    }

    public String getAppName() {
        return appName;
    }

    public int getBuildNumber() {
        return buildNumber;
    }

    public long getStartTimeMillis() {
        return startTimeMillis;
    }

    public boolean isBuilding() {
        return building;
    }

    public String getStatus() {
        return status;
    }
}
