package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import io.jenkins.plugins.fleetstages.model.ArgoStatusDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;

/**
 * Package-private parser for Argo CD {@code /api/v1/applications/{app}} and {@code /resource-tree} JSON.
 */
final class ArgoJsonParser {

    static final int MAX_RESOURCE_NODES = 120;
    private static final Set<String> PRIORITY_KINDS = Set.of(
            "Application", "Service", "Ingress", "Deployment", "StatefulSet",
            "DaemonSet", "Job", "CronJob", "ReplicaSet", "Pod");

    private ArgoJsonParser() {
    }

    static ArgoStatusDto parseApplicationAndTree(
            String appName,
            String clusterName,
            String serverUrl,
            String appJsonBody,
            String treeJsonBody) {
        AppStatus status = parseApplicationStatus(appJsonBody);
        List<ArgoResourceNodeDto> resources = parseResourceTree(treeJsonBody);
        return new ArgoStatusDto(
                appName, clusterName, serverUrl,
                status.syncStatus, status.healthStatus, status.revision, null, resources);
    }

    static AppStatus parseApplicationStatus(String appJsonBody) {
        String syncStatus = null;
        String healthStatus = null;
        String revision = null;

        if (appJsonBody != null && !appJsonBody.isBlank()) {
            JSONObject appObj = JSONObject.fromObject(appJsonBody);
            JSONObject statusObj = appObj.optJSONObject("status");
            if (statusObj != null) {
                JSONObject syncObj = statusObj.optJSONObject("sync");
                if (syncObj != null) {
                    syncStatus = optNonBlank(syncObj, "status");
                    revision = optNonBlank(syncObj, "revision");
                }
                JSONObject healthObj = statusObj.optJSONObject("health");
                if (healthObj != null) {
                    healthStatus = optNonBlank(healthObj, "status");
                }
            }
        }
        return new AppStatus(syncStatus, healthStatus, revision);
    }

    static final class AppStatus {
        final String syncStatus;
        final String healthStatus;
        final String revision;

        AppStatus(String syncStatus, String healthStatus, String revision) {
            this.syncStatus = syncStatus;
            this.healthStatus = healthStatus;
            this.revision = revision;
        }
    }

    static List<ArgoResourceNodeDto> parseResourceTree(String treeJsonBody) {
        if (treeJsonBody == null || treeJsonBody.isBlank()) {
            return Collections.emptyList();
        }
        JSONObject treeObj = JSONObject.fromObject(treeJsonBody);
        JSONArray nodes = treeObj.optJSONArray("nodes");
        if (nodes == null || nodes.isEmpty()) {
            return Collections.emptyList();
        }

        List<ArgoResourceNodeDto> parsed = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String kind = optNonBlank(n, "kind");
            if (kind != null && !PRIORITY_KINDS.contains(kind) && parsed.size() >= MAX_RESOURCE_NODES) {
                continue;
            }
            String uid = optNonBlank(n, "uid");
            String name = optNonBlank(n, "name");
            JSONObject health = n.optJSONObject("health");
            String healthStatus = health != null ? optNonBlank(health, "status") : null;
            String message = health != null ? optNonBlank(health, "message") : null;
            if (message == null) {
                message = extractInfoMessage(n.optJSONArray("info"));
            }
            if (healthStatus == null && message != null) {
                healthStatus = message;
            }

            List<String> parentUids = extractParentUids(n.optJSONArray("parentRefs"));
            parsed.add(new ArgoResourceNodeDto(uid, kind, name, healthStatus, message, parentUids));
            if (parsed.size() >= MAX_RESOURCE_NODES) {
                break;
            }
        }
        return parsed;
    }

    private static List<String> extractParentUids(JSONArray parentRefs) {
        if (parentRefs == null || parentRefs.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> uids = new ArrayList<>(parentRefs.size());
        for (int i = 0; i < parentRefs.size(); i++) {
            JSONObject ref = parentRefs.optJSONObject(i);
            String parentUid = ref != null ? optNonBlank(ref, "uid") : null;
            if (parentUid != null) {
                uids.add(parentUid);
            }
        }
        return uids;
    }

    private static String extractInfoMessage(JSONArray info) {
        if (info == null || info.isEmpty()) {
            return null;
        }
        for (int i = 0; i < info.size(); i++) {
            JSONObject item = info.optJSONObject(i);
            if (item == null) continue;
            String name = optNonBlank(item, "name");
            String val = optNonBlank(item, "value");
            if (val != null && ("Reason".equalsIgnoreCase(name) || "Status".equalsIgnoreCase(name))) {
                return val;
            }
        }
        return null;
    }

    private static String optNonBlank(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key) == null) {
            return null;
        }
        Object raw = obj.get(key);
        if (raw instanceof net.sf.json.JSONNull) {
            return null;
        }
        String text = String.valueOf(raw).trim();
        return text.isEmpty() ? null : text;
    }
}
