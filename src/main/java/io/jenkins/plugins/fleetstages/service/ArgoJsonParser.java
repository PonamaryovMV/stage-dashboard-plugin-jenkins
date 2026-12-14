package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import io.jenkins.plugins.fleetstages.model.ArgoStatusDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;

/**
 * Package-private parser for Argo CD {@code /api/v1/applications/{app}} and {@code /resource-tree} JSON.
 */
final class ArgoJsonParser {

    static final int MAX_RESOURCE_NODES = 500;

    private ArgoJsonParser() {
    }

    static ArgoStatusDto parseApplicationAndTree(
            String appName,
            String clusterName,
            String serverUrl,
            String appJsonBody,
            String treeJsonBody) {
        AppStatus status = parseApplicationStatus(appJsonBody);
        List<ArgoResourceNodeDto> resources = applySyncStatuses(parseResourceTree(treeJsonBody), status);
        return new ArgoStatusDto(
                appName, clusterName, serverUrl,
                status.syncStatus, status.healthStatus, status.revision, null, resources);
    }

    static AppStatus parseApplicationStatus(String appJsonBody) {
        String syncStatus = null;
        String healthStatus = null;
        String revision = null;
        Map<String, String> resourceSyncByKey = new HashMap<>();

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
                JSONArray resArr = statusObj.optJSONArray("resources");
                if (resArr != null) {
                    for (int i = 0; i < resArr.size(); i++) {
                        JSONObject r = resArr.optJSONObject(i);
                        if (r == null) continue;
                        String resSync = optNonBlank(r, "status");
                        String kind = optNonBlank(r, "kind");
                        String name = optNonBlank(r, "name");
                        if (resSync == null || kind == null || name == null) continue;
                        String group = r.has("group") ? r.optString("group", "").trim() : "";
                        String namespace = optNonBlank(r, "namespace");
                        resourceSyncByKey.put(exactSyncKey(group, kind, namespace, name), resSync);
                        resourceSyncByKey.putIfAbsent(shortSyncKey(kind, namespace, name), resSync);
                    }
                }
            }
        }
        return new AppStatus(syncStatus, healthStatus, revision, resourceSyncByKey);
    }

    static final class AppStatus {
        final String syncStatus;
        final String healthStatus;
        final String revision;
        final Map<String, String> resourceSyncByKey;

        AppStatus(String syncStatus, String healthStatus, String revision) {
            this(syncStatus, healthStatus, revision, Collections.emptyMap());
        }

        AppStatus(String syncStatus, String healthStatus, String revision, Map<String, String> resourceSyncByKey) {
            this.syncStatus = syncStatus;
            this.healthStatus = healthStatus;
            this.revision = revision;
            this.resourceSyncByKey = resourceSyncByKey != null
                    ? Collections.unmodifiableMap(resourceSyncByKey)
                    : Collections.emptyMap();
        }

        String resolveSyncStatus(ArgoResourceNodeDto node) {
            if (node == null || resourceSyncByKey.isEmpty()) {
                return null;
            }
            String exact = resourceSyncByKey.get(
                    exactSyncKey(node.getGroup(), node.getKind(), node.getNamespace(), node.getName()));
            if (exact != null) {
                return exact;
            }
            return resourceSyncByKey.get(shortSyncKey(node.getKind(), node.getNamespace(), node.getName()));
        }
    }

    static List<ArgoResourceNodeDto> applySyncStatuses(List<ArgoResourceNodeDto> nodes, AppStatus status) {
        if (nodes == null || nodes.isEmpty() || status == null) {
            return nodes != null ? nodes : Collections.emptyList();
        }
        Map<String, ArgoResourceNodeDto> byUid = new HashMap<>();
        List<ArgoResourceNodeDto> enriched = new ArrayList<>(nodes.size());
        for (ArgoResourceNodeDto node : nodes) {
            String resolved = node.getSyncStatus() != null ? node.getSyncStatus() : status.resolveSyncStatus(node);
            ArgoResourceNodeDto next = (resolved != null && !resolved.equals(node.getSyncStatus()))
                    ? new ArgoResourceNodeDto(
                            node.getUid(), node.getGroup(), node.getKind(), node.getNamespace(),
                            node.getName(), node.getAppName(), resolved, node.getHealthStatus(),
                            node.getMessage(), node.getParentUids())
                    : node;
            enriched.add(next);
            if (next.getUid() != null) {
                byUid.put(next.getUid(), next);
            }
        }
        return inheritParentSyncStatuses(enriched, byUid, status.syncStatus);
    }

    static List<ArgoResourceNodeDto> inheritParentSyncStatuses(
            List<ArgoResourceNodeDto> nodes,
            Map<String, ArgoResourceNodeDto> byUid,
            String fallbackAppSync) {
        List<ArgoResourceNodeDto> result = new ArrayList<>(nodes.size());
        for (ArgoResourceNodeDto node : nodes) {
            if (node.getSyncStatus() != null && !node.getSyncStatus().isBlank()) {
                result.add(node);
                continue;
            }
            String inherited = resolveInheritedSync(node, byUid, 0);
            if (inherited == null) {
                inherited = fallbackAppSync;
            }
            if (inherited != null && !inherited.isBlank()) {
                result.add(new ArgoResourceNodeDto(
                        node.getUid(), node.getGroup(), node.getKind(), node.getNamespace(),
                        node.getName(), node.getAppName(), inherited, node.getHealthStatus(),
                        node.getMessage(), node.getParentUids()));
            } else {
                result.add(node);
            }
        }
        return result;
    }

    private static String resolveInheritedSync(
            ArgoResourceNodeDto node, Map<String, ArgoResourceNodeDto> byUid, int depth) {
        if (node == null || depth > 6 || node.getParentUids().isEmpty()) {
            return null;
        }
        for (String parentUid : node.getParentUids()) {
            ArgoResourceNodeDto parent = byUid.get(parentUid);
            if (parent == null) continue;
            if (parent.getSyncStatus() != null && !parent.getSyncStatus().isBlank()) {
                return parent.getSyncStatus();
            }
            String ancestorSync = resolveInheritedSync(parent, byUid, depth + 1);
            if (ancestorSync != null) {
                return ancestorSync;
            }
        }
        return null;
    }

    private static String exactSyncKey(String group, String kind, String namespace, String name) {
        return norm(group) + "|" + norm(kind) + "|" + norm(namespace) + "|" + norm(name);
    }

    private static String shortSyncKey(String kind, String namespace, String name) {
        return norm(kind) + "|" + norm(namespace) + "|" + norm(name);
    }

    private static String norm(String value) {
        return value != null ? value.trim().toLowerCase(Locale.ROOT) : "";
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
            String uid = optNonBlank(n, "uid");
            String group = n.has("group") ? n.optString("group", "").trim() : null;
            String namespace = optNonBlank(n, "namespace");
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
            parsed.add(new ArgoResourceNodeDto(
                    uid, group, kind, namespace, name, null, healthStatus, message, parentUids));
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
