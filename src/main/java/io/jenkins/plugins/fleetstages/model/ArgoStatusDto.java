package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing Argo CD application sync/health status and Kubernetes resource tree.
 */
public class ArgoStatusDto {

    private String appName;
    private String clusterName;
    private String serverUrl;
    private String syncStatus;
    private String healthStatus;
    private String revision;
    private String error;
    private boolean resourcesHidden;
    private int hiddenResourceCount;
    private int resourceLimit;
    private List<ArgoResourceNodeDto> resources = new ArrayList<>();

    public ArgoStatusDto() {
    }

    public ArgoStatusDto(
            String appName,
            String clusterName,
            String serverUrl,
            String syncStatus,
            String healthStatus,
            String revision,
            String error,
            List<ArgoResourceNodeDto> resources) {
        this(appName, clusterName, serverUrl, syncStatus, healthStatus, revision, error, resources, false, 0, 0);
    }

    public ArgoStatusDto(
            String appName,
            String clusterName,
            String serverUrl,
            String syncStatus,
            String healthStatus,
            String revision,
            String error,
            List<ArgoResourceNodeDto> resources,
            boolean resourcesHidden,
            int hiddenResourceCount,
            int resourceLimit) {
        this.appName = appName;
        this.clusterName = clusterName;
        this.serverUrl = serverUrl;
        this.syncStatus = syncStatus;
        this.healthStatus = healthStatus;
        this.revision = revision;
        this.error = error;
        this.resourcesHidden = resourcesHidden;
        this.hiddenResourceCount = hiddenResourceCount;
        this.resourceLimit = resourceLimit;
        setResources(resources);
    }

    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }

    public String getClusterName() { return clusterName; }
    public void setClusterName(String clusterName) { this.clusterName = clusterName; }

    public String getServerUrl() { return serverUrl; }
    public void setServerUrl(String serverUrl) { this.serverUrl = serverUrl; }

    public String getSyncStatus() { return syncStatus; }
    public void setSyncStatus(String syncStatus) { this.syncStatus = syncStatus; }

    public String getHealthStatus() { return healthStatus; }
    public void setHealthStatus(String healthStatus) { this.healthStatus = healthStatus; }

    public String getRevision() { return revision; }
    public void setRevision(String revision) { this.revision = revision; }

    public String getError() { return error; }
    public void setError(String error) { this.error = error; }

    public boolean isResourcesHidden() { return resourcesHidden; }
    public void setResourcesHidden(boolean resourcesHidden) { this.resourcesHidden = resourcesHidden; }

    public int getHiddenResourceCount() { return hiddenResourceCount; }
    public void setHiddenResourceCount(int hiddenResourceCount) { this.hiddenResourceCount = hiddenResourceCount; }

    public int getResourceLimit() { return resourceLimit; }
    public void setResourceLimit(int resourceLimit) { this.resourceLimit = resourceLimit; }

    public List<ArgoResourceNodeDto> getResources() { return Collections.unmodifiableList(resources); }
    public void setResources(List<ArgoResourceNodeDto> resources) {
        this.resources = resources != null ? new ArrayList<>(resources) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("appName", orNull(appName));
        obj.put("clusterName", orNull(clusterName));
        obj.put("serverUrl", orNull(serverUrl));
        obj.put("syncStatus", orNull(syncStatus));
        obj.put("healthStatus", orNull(healthStatus));
        obj.put("revision", orNull(revision));
        obj.put("error", orNull(error));
        if (resourcesHidden) {
            obj.put("resourcesHidden", true);
            obj.put("hiddenResourceCount", hiddenResourceCount);
            obj.put("resourceLimit", resourceLimit);
        }
        JSONArray arr = new JSONArray();
        for (ArgoResourceNodeDto res : resources) {
            arr.add(res.toJson());
        }
        obj.put("resources", arr);
        return obj;
    }

    private static Object orNull(String value) {
        return value != null ? value : JSONNull.getInstance();
    }
}
