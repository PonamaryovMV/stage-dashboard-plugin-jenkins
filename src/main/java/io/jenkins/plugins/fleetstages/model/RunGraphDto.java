package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing one pipeline run (or queued item) and its extracted stage graph.
 */
public class RunGraphDto {

    private String uid;
    private String fp;
    private String app;
    private String jobFullName;
    private String jobUrl;
    private int buildNumber;
    private String buildUrl;
    private String status;
    private boolean building;
    private long startTimeMillis;
    private long durationMillis;
    private String sharedLibVersion;
    private int changesCount;
    private String nodeName;
    private String causeSummary;
    private String buildUser;
    private String gitBranch;
    private String gitCommitShort;
    private String gitBranchUrl;
    private String gitCommitUrl;
    private int testTotal;
    private int testFailed;
    private int testSkipped;
    private boolean queued;
    private Long queueId;
    private String queueWhy;
    private boolean waiting;
    private String waitReason;
    private String waitTarget;
    private String waitMessage;
    private long waitPauseMillis;
    private long waitSinceMillis;
    private boolean canAbort;
    private boolean canRebuild;
    private boolean hasParams;
    private String argoClusterName;
    private String argoAppName;
    private String argoChildApps;
    private String argoStageName;
    private ArgoStatusDto argoCd;
    private Map<String, String> tags = new LinkedHashMap<>();
    private List<UpstreamRunDto> upstream = new ArrayList<>();
    private int upstreamOverflowCount;
    private List<StageNodeDto> stages = new ArrayList<>();

    public RunGraphDto() {
    }

    public RunGraphDto(
            String uid, String fp, String app, String jobFullName, String jobUrl,
            int buildNumber, String buildUrl, String status, boolean building,
            long startTimeMillis, long durationMillis, String sharedLibVersion,
            int changesCount, List<StageNodeDto> stages) {
        this.uid = uid;
        this.fp = fp;
        this.app = app;
        this.jobFullName = jobFullName;
        this.jobUrl = jobUrl;
        this.buildNumber = buildNumber;
        this.buildUrl = buildUrl;
        this.status = status;
        this.building = building;
        this.startTimeMillis = startTimeMillis;
        this.durationMillis = durationMillis;
        this.sharedLibVersion = sharedLibVersion;
        this.changesCount = changesCount;
        setStages(stages);
    }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public String getFp() { return fp; }
    public void setFp(String fp) { this.fp = fp; }

    public String getApp() { return app; }
    public void setApp(String app) { this.app = app; }

    public String getJobFullName() { return jobFullName; }
    public void setJobFullName(String jobFullName) { this.jobFullName = jobFullName; }

    public String getJobUrl() { return jobUrl; }
    public void setJobUrl(String jobUrl) { this.jobUrl = jobUrl; }

    public int getBuildNumber() { return buildNumber; }
    public void setBuildNumber(int buildNumber) { this.buildNumber = buildNumber; }

    public String getBuildUrl() { return buildUrl; }
    public void setBuildUrl(String buildUrl) { this.buildUrl = buildUrl; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public boolean isBuilding() { return building; }
    public void setBuilding(boolean building) { this.building = building; }

    public long getStartTimeMillis() { return startTimeMillis; }
    public void setStartTimeMillis(long startTimeMillis) { this.startTimeMillis = startTimeMillis; }

    public long getDurationMillis() { return durationMillis; }
    public void setDurationMillis(long durationMillis) { this.durationMillis = durationMillis; }

    public String getSharedLibVersion() { return sharedLibVersion; }
    public void setSharedLibVersion(String sharedLibVersion) { this.sharedLibVersion = sharedLibVersion; }

    public int getChangesCount() { return changesCount; }
    public void setChangesCount(int changesCount) { this.changesCount = changesCount; }

    public String getNodeName() { return nodeName; }
    public void setNodeName(String nodeName) { this.nodeName = nodeName; }

    public String getCauseSummary() { return causeSummary; }
    public void setCauseSummary(String causeSummary) { this.causeSummary = causeSummary; }

    public String getBuildUser() { return buildUser; }
    public void setBuildUser(String buildUser) { this.buildUser = buildUser; }

    public String getGitBranch() { return gitBranch; }
    public void setGitBranch(String gitBranch) { this.gitBranch = gitBranch; }

    public String getGitCommitShort() { return gitCommitShort; }
    public void setGitCommitShort(String gitCommitShort) { this.gitCommitShort = gitCommitShort; }

    public String getGitBranchUrl() { return gitBranchUrl; }
    public void setGitBranchUrl(String gitBranchUrl) { this.gitBranchUrl = gitBranchUrl; }

    public String getGitCommitUrl() { return gitCommitUrl; }
    public void setGitCommitUrl(String gitCommitUrl) { this.gitCommitUrl = gitCommitUrl; }

    public int getTestTotal() { return testTotal; }
    public int getTestFailed() { return testFailed; }
    public int getTestSkipped() { return testSkipped; }
    public void setTestSummary(int total, int failed, int skipped) {
        this.testTotal = Math.max(0, total);
        this.testFailed = Math.max(0, failed);
        this.testSkipped = Math.max(0, skipped);
    }

    public boolean isQueued() { return queued; }
    public void setQueued(boolean queued) { this.queued = queued; }

    public Long getQueueId() { return queueId; }
    public void setQueueId(Long queueId) { this.queueId = queueId; }

    public String getQueueWhy() { return queueWhy; }
    public void setQueueWhy(String queueWhy) { this.queueWhy = queueWhy; }

    public boolean isWaiting() { return waiting; }
    public void setWaiting(boolean waiting) { this.waiting = waiting; }

    public String getWaitReason() { return waitReason; }
    public void setWaitReason(String waitReason) { this.waitReason = waitReason; }

    public String getWaitTarget() { return waitTarget; }
    public void setWaitTarget(String waitTarget) { this.waitTarget = waitTarget; }

    public String getWaitMessage() { return waitMessage; }
    public void setWaitMessage(String waitMessage) { this.waitMessage = waitMessage; }

    public long getWaitPauseMillis() { return waitPauseMillis; }
    public void setWaitPauseMillis(long waitPauseMillis) { this.waitPauseMillis = Math.max(0L, waitPauseMillis); }

    public long getWaitSinceMillis() { return waitSinceMillis; }
    public void setWaitSinceMillis(long waitSinceMillis) { this.waitSinceMillis = Math.max(0L, waitSinceMillis); }

    public boolean isCanAbort() { return canAbort; }
    public void setCanAbort(boolean canAbort) { this.canAbort = canAbort; }

    public boolean isCanRebuild() { return canRebuild; }
    public void setCanRebuild(boolean canRebuild) { this.canRebuild = canRebuild; }

    public boolean isHasParams() { return hasParams; }
    public void setHasParams(boolean hasParams) { this.hasParams = hasParams; }

    public String getArgoClusterName() { return argoClusterName; }
    public void setArgoClusterName(String argoClusterName) { this.argoClusterName = argoClusterName; }

    public String getArgoAppName() { return argoAppName; }
    public void setArgoAppName(String argoAppName) { this.argoAppName = argoAppName; }

    public String getArgoChildApps() { return argoChildApps; }
    public void setArgoChildApps(String argoChildApps) { this.argoChildApps = argoChildApps; }

    public String getArgoStageName() { return argoStageName; }
    public void setArgoStageName(String argoStageName) { this.argoStageName = argoStageName; }

    public ArgoStatusDto getArgoCd() { return argoCd; }
    public void setArgoCd(ArgoStatusDto argoCd) { this.argoCd = argoCd; }

    public Map<String, String> getTags() { return Collections.unmodifiableMap(tags); }
    public void setTags(Map<String, String> tags) {
        this.tags = tags != null ? new LinkedHashMap<>(tags) : new LinkedHashMap<>();
    }

    public List<UpstreamRunDto> getUpstream() { return Collections.unmodifiableList(upstream); }
    public void setUpstream(List<UpstreamRunDto> upstream) {
        this.upstream = upstream != null ? new ArrayList<>(upstream) : new ArrayList<>();
    }

    public int getUpstreamOverflowCount() { return upstreamOverflowCount; }
    public void setUpstreamOverflowCount(int upstreamOverflowCount) {
        this.upstreamOverflowCount = Math.max(0, upstreamOverflowCount);
    }

    public List<StageNodeDto> getStages() { return Collections.unmodifiableList(stages); }
    public void setStages(List<StageNodeDto> stages) {
        this.stages = stages != null ? new ArrayList<>(stages) : new ArrayList<>();
    }

    public RunGraphDto withScope(String scopedUid, String scopedFp) {
        return withScopeAndPermissions(scopedUid, scopedFp, canAbort, canRebuild);
    }

    /**
     * Prepends the current request's {@code contextPath} to relative {@code jobUrl} and {@code buildUrl}
     * on a per-request scoped copy (never on objects stored inside {@code GraphCache}, #A5).
     */
    public void applyContextPrefix(String contextPrefix) {
        if (contextPrefix == null || contextPrefix.isEmpty() || "/".equals(contextPrefix)) {
            return;
        }
        String prefix = contextPrefix.endsWith("/") ? contextPrefix.substring(0, contextPrefix.length() - 1) : contextPrefix;
        if (jobUrl != null && jobUrl.startsWith("/") && !jobUrl.startsWith(prefix + "/")) {
            this.jobUrl = prefix + jobUrl;
        }
        if (buildUrl != null && buildUrl.startsWith("/") && !buildUrl.startsWith(prefix + "/")) {
            this.buildUrl = prefix + buildUrl;
        }
    }

    /**
     * Freezes top-level collections so cached instances in {@code GraphCache} cannot be mutated (#A14).
     */
    public void freeze() {
        this.tags = tags == null || tags.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(tags));
        this.upstream = upstream == null || upstream.isEmpty()
                ? Collections.emptyList()
                : List.copyOf(upstream);
        this.stages = stages == null || stages.isEmpty()
                ? Collections.emptyList()
                : List.copyOf(stages);
    }

    public RunGraphDto withScopeAndPermissions(
            String scopedUid, String scopedFp, boolean abortAllowed, boolean rebuildAllowed) {
        RunGraphDto copy = new RunGraphDto(
                scopedUid, scopedFp, app, jobFullName, jobUrl, buildNumber, buildUrl,
                status, building, startTimeMillis, durationMillis, sharedLibVersion, changesCount, stages);
        copy.setNodeName(nodeName);
        copy.setCauseSummary(causeSummary);
        copy.setBuildUser(buildUser);
        copy.setGitBranch(gitBranch);
        copy.setGitCommitShort(gitCommitShort);
        copy.setGitBranchUrl(gitBranchUrl);
        copy.setGitCommitUrl(gitCommitUrl);
        copy.setTestSummary(testTotal, testFailed, testSkipped);
        copy.setQueued(queued);
        copy.setQueueId(queueId);
        copy.setQueueWhy(queueWhy);
        copy.setWaiting(waiting);
        copy.setWaitReason(waitReason);
        copy.setWaitTarget(waitTarget);
        copy.setWaitMessage(waitMessage);
        copy.setWaitPauseMillis(waitPauseMillis);
        copy.setWaitSinceMillis(waitSinceMillis);
        copy.setCanAbort(abortAllowed);
        copy.setCanRebuild(rebuildAllowed);
        copy.setHasParams(hasParams);
        copy.setArgoClusterName(argoClusterName);
        copy.setArgoAppName(argoAppName);
        copy.setArgoChildApps(argoChildApps);
        copy.setArgoStageName(argoStageName);
        copy.setArgoCd(argoCd);
        copy.setTags(tags);
        copy.setUpstream(upstream);
        copy.setUpstreamOverflowCount(upstreamOverflowCount);
        return copy;
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("uid", orNull(uid));
        obj.put("fp", orNull(fp));
        obj.put("app", orNull(app));
        obj.put("jobFullName", orNull(jobFullName));
        obj.put("jobUrl", orNull(jobUrl));
        obj.put("buildNumber", buildNumber);
        obj.put("buildUrl", orNull(buildUrl));
        obj.put("status", orNull(status));
        obj.put("building", building);
        obj.put("startTimeMillis", startTimeMillis);
        obj.put("durationMillis", durationMillis);
        obj.put("sharedLibVersion", orNull(sharedLibVersion));
        obj.put("changesCount", changesCount);
        obj.put("nodeName", orNull(nodeName));
        obj.put("causeSummary", orNull(causeSummary));
        if (buildUser != null) {
            obj.put("buildUser", buildUser);
        }
        obj.put("gitBranch", orNull(gitBranch));
        obj.put("gitCommitShort", orNull(gitCommitShort));
        if (gitBranchUrl != null) {
            obj.put("gitBranchUrl", gitBranchUrl);
        }
        if (gitCommitUrl != null) {
            obj.put("gitCommitUrl", gitCommitUrl);
        }
        if (testTotal > 0) {
            JSONObject testObj = new JSONObject();
            testObj.put("total", testTotal);
            testObj.put("failed", testFailed);
            testObj.put("skipped", testSkipped);
            testObj.put("passed", Math.max(0, testTotal - testFailed - testSkipped));
            obj.put("testSummary", testObj);
        } else {
            obj.put("testSummary", JSONNull.getInstance());
        }
        obj.put("queued", queued);
        obj.put("queueId", queueId != null ? queueId : JSONNull.getInstance());
        obj.put("queueWhy", orNull(queueWhy));
        if (waiting || waitPauseMillis > 0L) {
            obj.put("waiting", waiting);
            obj.put("waitReason", orNull(waitReason));
            obj.put("waitTarget", orNull(waitTarget));
            obj.put("waitMessage", orNull(waitMessage));
            obj.put("waitPauseMillis", waitPauseMillis);
            if (waiting && waitSinceMillis > 0L) {
                obj.put("waitSinceMillis", waitSinceMillis);
            }
        }
        obj.put("canAbort", canAbort);
        obj.put("canRebuild", canRebuild);
        obj.put("hasParams", hasParams);
        obj.put("argoStageName", orNull(argoStageName));
        obj.put("argoCd", argoCd != null ? argoCd.toJson() : JSONNull.getInstance());
        JSONObject tagsObj = new JSONObject();
        for (Map.Entry<String, String> entry : tags.entrySet()) {
            tagsObj.put(entry.getKey(), entry.getValue());
        }
        obj.put("tags", tagsObj);
        JSONArray upstreamArray = new JSONArray();
        for (UpstreamRunDto up : upstream) {
            upstreamArray.add(up.toJson());
        }
        obj.put("upstream", upstreamArray);
        obj.put("upstreamOverflowCount", upstreamOverflowCount);
        JSONArray stagesArray = new JSONArray();
        for (StageNodeDto stage : stages) {
            stagesArray.add(stage.toJson());
        }
        obj.put("stages", stagesArray);
        return obj;
    }

    private static Object orNull(String value) {
        return value != null ? value : JSONNull.getInstance();
    }
}
