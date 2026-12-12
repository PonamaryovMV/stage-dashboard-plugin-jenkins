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
    private String kind;
    private String name;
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
        this.uid = uid;
        this.kind = kind;
        this.name = name;
        this.healthStatus = healthStatus;
        this.message = message;
        setParentUids(parentUids);
    }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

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
        obj.put("kind", kind != null ? kind : JSONNull.getInstance());
        obj.put("name", name != null ? name : JSONNull.getInstance());
        obj.put("healthStatus", healthStatus != null ? healthStatus : JSONNull.getInstance());
        obj.put("message", message != null ? message : JSONNull.getInstance());
        JSONArray parents = new JSONArray();
        parents.addAll(parentUids);
        obj.put("parentUids", parents);
        return obj;
    }
}
