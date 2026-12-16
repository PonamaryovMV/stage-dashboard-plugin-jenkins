package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;

/**
 * Top-level response DTO for {@code GET api/runs}.
 */
public class FleetRunsResponse {

    private long generatedAt;
    private long rev;
    private boolean hasRunning;
    private boolean hasMore;
    private Long nextBeforeStartTime;
    private List<String> folders = new ArrayList<>();
    private List<String> availableTags = new ArrayList<>();
    private List<FailureClusterDto> clusters = new ArrayList<>();
    private Map<String, String> i18n = new LinkedHashMap<>();
    private List<RunGraphDto> runs = new ArrayList<>();

    public FleetRunsResponse() {
    }

    public FleetRunsResponse(
            long generatedAt,
            boolean hasRunning,
            List<String> folders,
            List<RunGraphDto> runs) {
        this(generatedAt, hasRunning, folders, null, null, runs);
    }

    public FleetRunsResponse(
            long generatedAt,
            boolean hasRunning,
            List<String> folders,
            List<String> availableTags,
            List<FailureClusterDto> clusters,
            List<RunGraphDto> runs) {
        this.generatedAt = generatedAt;
        this.hasRunning = hasRunning;
        setFolders(folders);
        setAvailableTags(availableTags);
        setClusters(clusters);
        setRuns(runs);
    }

    public long getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(long generatedAt) { this.generatedAt = generatedAt; }

    public long getRev() { return rev; }
    public void setRev(long rev) { this.rev = rev; }

    public boolean isHasRunning() { return hasRunning; }
    public void setHasRunning(boolean hasRunning) { this.hasRunning = hasRunning; }

    public boolean isHasMore() { return hasMore; }
    public void setHasMore(boolean hasMore) { this.hasMore = hasMore; }

    public Long getNextBeforeStartTime() { return nextBeforeStartTime; }
    public void setNextBeforeStartTime(Long nextBeforeStartTime) { this.nextBeforeStartTime = nextBeforeStartTime; }

    public List<String> getFolders() { return Collections.unmodifiableList(folders); }
    public void setFolders(List<String> folders) {
        this.folders = folders != null ? new ArrayList<>(folders) : new ArrayList<>();
    }

    public List<String> getAvailableTags() { return Collections.unmodifiableList(availableTags); }
    public void setAvailableTags(List<String> availableTags) {
        this.availableTags = availableTags != null ? new ArrayList<>(availableTags) : new ArrayList<>();
    }

    public List<FailureClusterDto> getClusters() { return Collections.unmodifiableList(clusters); }
    public void setClusters(List<FailureClusterDto> clusters) {
        this.clusters = clusters != null ? new ArrayList<>(clusters) : new ArrayList<>();
    }

    public Map<String, String> getI18n() { return Collections.unmodifiableMap(i18n); }
    public void setI18n(Map<String, String> i18n) {
        this.i18n = i18n != null ? new LinkedHashMap<>(i18n) : new LinkedHashMap<>();
    }

    public List<RunGraphDto> getRuns() { return Collections.unmodifiableList(runs); }
    public void setRuns(List<RunGraphDto> runs) {
        this.runs = runs != null ? new ArrayList<>(runs) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("generatedAt", generatedAt);
        obj.put("rev", rev);
        obj.put("hasRunning", hasRunning);
        obj.put("hasMore", hasMore);
        obj.put("nextBeforeStartTime", nextBeforeStartTime != null ? nextBeforeStartTime : net.sf.json.JSONNull.getInstance());
        JSONArray folderArray = new JSONArray();
        folderArray.addAll(folders);
        obj.put("folders", folderArray);
        JSONArray tagsArray = new JSONArray();
        tagsArray.addAll(availableTags);
        obj.put("availableTags", tagsArray);
        JSONArray clustersArray = new JSONArray();
        for (FailureClusterDto cluster : clusters) {
            clustersArray.add(cluster.toJson());
        }
        obj.put("clusters", clustersArray);
        JSONObject i18nObj = new JSONObject();
        for (Map.Entry<String, String> entry : i18n.entrySet()) {
            i18nObj.put(entry.getKey(), entry.getValue());
        }
        obj.put("i18n", i18nObj);
        JSONArray runsArray = new JSONArray();
        for (RunGraphDto run : runs) {
            runsArray.add(run.toJson());
        }
        obj.put("runs", runsArray);
        return obj;
    }
}
