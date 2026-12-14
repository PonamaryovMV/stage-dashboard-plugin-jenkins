package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing one Kubernetes resource node from Argo CD {@code /resource-tree}.
 */
public class ArgoResourceNodeDto {

    private String uid;
    private String group;
    private String kind;
    private String namespace;
    private String name;
    private String appName;
    private String syncStatus;
    private String healthStatus;
    private String message;
    private List<String> parentUids = new ArrayList<>();

    public ArgoResourceNodeDto() {
    }

    public ArgoResourceNodeDto(
            String kind,
            String name,
            String healthStatus,
            String message,
            List<String> parentUids) {
        this(null, kind, name, healthStatus, message, parentUids);
    }

    public ArgoResourceNodeDto(
            String uid,
            String kind,
            String name,
            String healthStatus,
            String message,
            List<String> parentUids) {
        this(uid, null, kind, null, name, null, healthStatus, message, parentUids);
    }

    public ArgoResourceNodeDto(
            String uid,
            String group,
            String kind,
            String namespace,
            String name,
            String appName,
            String healthStatus,
            String message,
            List<String> parentUids) {
        this(uid, group, kind, namespace, name, appName, null, healthStatus, message, parentUids);
    }

    public ArgoResourceNodeDto(
            String uid,
            String group,
            String kind,
            String namespace,
            String name,
            String appName,
            String syncStatus,
            String healthStatus,
            String message,
            List<String> parentUids) {
        this.uid = uid;
        this.group = group;
        this.kind = kind;
        this.namespace = namespace;
        this.name = name;
        this.appName = appName;
        this.syncStatus = syncStatus;
        this.healthStatus = healthStatus;
        this.message = message;
        setParentUids(parentUids);
    }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public String getGroup() { return group; }
    public void setGroup(String group) { this.group = group; }

    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }

    public String getNamespace() { return namespace; }
    public void setNamespace(String namespace) { this.namespace = namespace; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }

    public String getSyncStatus() { return syncStatus; }
    public void setSyncStatus(String syncStatus) { this.syncStatus = syncStatus; }

    public String getHealthStatus() { return healthStatus; }
    public void setHealthStatus(String healthStatus) { this.healthStatus = healthStatus; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public List<String> getParentUids() { return Collections.unmodifiableList(parentUids); }
    public void setParentUids(List<String> parentUids) {
        this.parentUids = parentUids != null ? new ArrayList<>(parentUids) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        if (uid != null) {
            obj.put("uid", uid);
        }
        if (group != null) {
            obj.put("group", group);
        }
        obj.put("kind", kind != null ? kind : JSONNull.getInstance());
        if (namespace != null) {
            obj.put("namespace", namespace);
        }
        obj.put("name", name != null ? name : JSONNull.getInstance());
        if (appName != null) {
            obj.put("appName", appName);
        }
        if (syncStatus != null) {
            obj.put("syncStatus", syncStatus);
        }
        obj.put("healthStatus", healthStatus != null ? healthStatus : JSONNull.getInstance());
        obj.put("message", message != null ? message : JSONNull.getInstance());
        JSONArray parents = new JSONArray();
        parents.addAll(parentUids);
        obj.put("parentUids", parents);
        return obj;
    }
}
