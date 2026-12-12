package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing a cluster of repeated failures across multiple runs/apps (FR-09).
 */
public class FailureClusterDto {

    private String stageName;
    private String normalizedError;
    private int count;
    private List<String> apps = new ArrayList<>();
    private String filterQuery;

    public FailureClusterDto() {
    }

    public FailureClusterDto(
            String stageName,
            String normalizedError,
            int count,
            List<String> apps,
            String filterQuery) {
        this.stageName = stageName;
        this.normalizedError = normalizedError;
        this.count = count;
        setApps(apps);
        this.filterQuery = filterQuery;
    }

    public String getStageName() { return stageName; }
    public void setStageName(String stageName) { this.stageName = stageName; }

    public String getNormalizedError() { return normalizedError; }
    public void setNormalizedError(String normalizedError) { this.normalizedError = normalizedError; }

    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }

    public List<String> getApps() { return Collections.unmodifiableList(apps); }
    public void setApps(List<String> apps) {
        this.apps = apps != null ? new ArrayList<>(apps) : new ArrayList<>();
    }

    public String getFilterQuery() { return filterQuery; }
    public void setFilterQuery(String filterQuery) { this.filterQuery = filterQuery; }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("stageName", stageName != null ? stageName : JSONNull.getInstance());
        obj.put("normalizedError", normalizedError != null ? normalizedError : JSONNull.getInstance());
        obj.put("count", count);
        JSONArray appsArr = new JSONArray();
        appsArr.addAll(apps);
        obj.put("apps", appsArr);
        obj.put("filterQuery", filterQuery != null ? filterQuery : JSONNull.getInstance());
        return obj;
    }
}
