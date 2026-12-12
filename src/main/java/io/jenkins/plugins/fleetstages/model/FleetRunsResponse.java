package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;

/**
 * Top-level response DTO for {@code GET api/runs}.
 */
public class FleetRunsResponse {

    private long generatedAt;
    private boolean hasRunning;
    private List<String> folders = new ArrayList<>();
    private List<RunGraphDto> runs = new ArrayList<>();

    public FleetRunsResponse() {
    }

    public FleetRunsResponse(
            long generatedAt,
            boolean hasRunning,
            List<String> folders,
            List<RunGraphDto> runs) {
        this.generatedAt = generatedAt;
        this.hasRunning = hasRunning;
        setFolders(folders);
        setRuns(runs);
    }

    public long getGeneratedAt() {
        return generatedAt;
    }

    public void setGeneratedAt(long generatedAt) {
        this.generatedAt = generatedAt;
    }

    public boolean isHasRunning() {
        return hasRunning;
    }

    public void setHasRunning(boolean hasRunning) {
        this.hasRunning = hasRunning;
    }

    public List<String> getFolders() {
        return Collections.unmodifiableList(folders);
    }

    public void setFolders(List<String> folders) {
        this.folders = folders != null ? new ArrayList<>(folders) : new ArrayList<>();
    }

    public List<RunGraphDto> getRuns() {
        return Collections.unmodifiableList(runs);
    }

    public void setRuns(List<RunGraphDto> runs) {
        this.runs = runs != null ? new ArrayList<>(runs) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("generatedAt", generatedAt);
        obj.put("hasRunning", hasRunning);
        JSONArray folderArray = new JSONArray();
        folderArray.addAll(folders);
        obj.put("folders", folderArray);
        JSONArray runsArray = new JSONArray();
        for (RunGraphDto run : runs) {
            runsArray.add(run.toJson());
        }
        obj.put("runs", runsArray);
        return obj;
    }
}
