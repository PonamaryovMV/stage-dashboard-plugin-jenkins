package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Package-private helper for parsing comma-separated Argo CD app names, filtering/linking root and child
 * {@code Application} nodes (App of Apps depth 1), applying per-resource sync statuses, and enforcing
 * the global child-resource display limit.
 */
final class ArgoAppTreeMerger {

    static final int MAX_ROOT_APPS = 5;
    static final int MAX_CHILD_APPS = 20;

    private ArgoAppTreeMerger() {
    }

    static List<String> parseAppNames(String rawAppNames) {
        if (rawAppNames == null || rawAppNames.isBlank()) {
            return Collections.emptyList();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String part : rawAppNames.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                unique.add(trimmed);
                if (unique.size() >= MAX_ROOT_APPS) {
                    break;
                }
            }
        }
        return new ArrayList<>(unique);
    }

    static Set<String> parseChildAppFilter(String rawChildApps) {
        if (rawChildApps == null || rawChildApps.isBlank()) {
            return Collections.emptySet();
        }
        Set<String> filter = new LinkedHashSet<>();
        for (String part : rawChildApps.split(",")) {
            String trimmed = part.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                filter.add(trimmed);
            }
        }
        return filter;
    }

    static List<ArgoResourceNodeDto> prepareRootTree(
            String rootAppName,
            ArgoJsonParser.AppStatus appStatus,
            List<ArgoResourceNodeDto> parsedNodes,
            Set<String> childAppFilter,
            List<ArgoResourceNodeDto> childAppsOut) {
        String rootUid = findApplicationUid(parsedNodes, rootAppName);
        boolean hasRootNode = rootUid != null;
        if (rootUid == null) {
            rootUid = "app:" + rootAppName;
        }
        String rootSync = appStatus != null ? appStatus.syncStatus : null;

        List<ArgoResourceNodeDto> result = new ArrayList<>(parsedNodes.size() + 1);
        if (!hasRootNode) {
            result.add(new ArgoResourceNodeDto(
                    rootUid,
                    "argoproj.io",
                    "Application",
                    null,
                    rootAppName,
                    rootAppName,
                    rootSync,
                    appStatus != null ? appStatus.healthStatus : null,
                    null,
                    Collections.emptyList()));
        }

        boolean hasChildFilter = childAppFilter != null && !childAppFilter.isEmpty();
        for (ArgoResourceNodeDto node : parsedNodes) {
            boolean isRootApp = isApplication(node) && rootAppName.equalsIgnoreCase(safeTrim(node.getName()));
            if (isRootApp) {
                String uid = nonBlank(node.getUid(), rootUid);
                String sync = nonBlank(node.getSyncStatus(), rootSync);
                result.add(withMetadata(node, uid, node.getParentUids(), rootAppName, sync));
                continue;
            }
            List<String> parents = node.getParentUids().isEmpty()
                    ? List.of(rootUid)
                    : node.getParentUids();
            String uid = node.getUid();
            String resolvedSync = resolveSync(node, appStatus);
            if (isApplication(node) && node.getName() != null) {
                String normalizedChild = safeTrim(node.getName()).toLowerCase(Locale.ROOT);
                if (hasChildFilter && !childAppFilter.contains(normalizedChild)) {
                    continue;
                }
                String childUid = nonBlank(uid, node.getName());
                ArgoResourceNodeDto prepared = withMetadata(node, childUid, parents, node.getName(), resolvedSync);
                childAppsOut.add(prepared);
                result.add(prepared);
            } else {
                result.add(withMetadata(node, uid, parents, rootAppName, resolvedSync));
            }
        }
        return propagateSyncStatuses(result, rootSync);
    }

    static List<ArgoResourceNodeDto> prepareChildTree(
            ArgoResourceNodeDto childApp,
            ArgoJsonParser.AppStatus childAppStatus,
            List<ArgoResourceNodeDto> parsedNodes) {
        String childUid = nonBlank(childApp.getUid(), childApp.getName());
        Set<String> childTreeUids = new HashSet<>();
        for (ArgoResourceNodeDto node : parsedNodes) {
            if (node.getUid() != null) {
                childTreeUids.add(node.getUid());
            }
        }

        List<ArgoResourceNodeDto> result = new ArrayList<>(parsedNodes.size());
        for (ArgoResourceNodeDto node : parsedNodes) {
            if (isApplication(node)
                    && (childUid.equals(node.getUid()) || safeTrim(childApp.getName()).equalsIgnoreCase(safeTrim(node.getName())))) {
                continue;
            }
            List<String> parents = node.getParentUids();
            if (needsChildParentLink(parents, childUid, childTreeUids)) {
                parents = List.of(childUid);
            }
            String resolvedSync = resolveSync(node, childAppStatus);
            result.add(withMetadata(node, node.getUid(), parents, childApp.getName(), resolvedSync));
        }
        String childFallbackSync = childAppStatus != null
                ? nonBlank(childAppStatus.syncStatus, childApp.getSyncStatus())
                : childApp.getSyncStatus();
        return propagateSyncStatuses(result, childFallbackSync);
    }

    private static List<ArgoResourceNodeDto> propagateSyncStatuses(
            List<ArgoResourceNodeDto> nodes, String fallbackAppSync) {
        Map<String, ArgoResourceNodeDto> byUid = new LinkedHashMap<>();
        for (ArgoResourceNodeDto node : nodes) {
            if (node.getUid() != null) {
                byUid.put(node.getUid(), node);
            }
        }
        return ArgoJsonParser.inheritParentSyncStatuses(nodes, byUid, fallbackAppSync);
    }

    static void updateChildAppNode(
            Map<String, ArgoResourceNodeDto> mergedByKey,
            ArgoResourceNodeDto childApp,
            ArgoJsonParser.AppStatus childAppStatus) {
        if (childApp == null || childAppStatus == null) {
            return;
        }
        String key = nodeKey(childApp);
        ArgoResourceNodeDto existing = mergedByKey.get(key);
        if (existing == null) {
            return;
        }
        String sync = nonBlank(childAppStatus.syncStatus, existing.getSyncStatus());
        String health = nonBlank(childAppStatus.healthStatus, existing.getHealthStatus());
        mergedByKey.put(key, new ArgoResourceNodeDto(
                existing.getUid(),
                existing.getGroup(),
                existing.getKind(),
                existing.getNamespace(),
                existing.getName(),
                existing.getAppName(),
                sync,
                health,
                existing.getMessage(),
                existing.getParentUids()));
    }

    static ResourceLimitResult applyResourceLimit(
            List<ArgoResourceNodeDto> allNodes,
            boolean hideOverLimit,
            int maxChildResources) {
        if (!hideOverLimit || maxChildResources <= 0 || allNodes == null || allNodes.isEmpty()) {
            return new ResourceLimitResult(allNodes != null ? allNodes : Collections.emptyList(), false, 0, maxChildResources);
        }
        int nonAppCount = 0;
        for (ArgoResourceNodeDto node : allNodes) {
            if (!isApplication(node)) {
                nonAppCount++;
            }
        }
        if (nonAppCount <= maxChildResources) {
            return new ResourceLimitResult(allNodes, false, 0, maxChildResources);
        }
        List<ArgoResourceNodeDto> appsOnly = new ArrayList<>();
        for (ArgoResourceNodeDto node : allNodes) {
            if (isApplication(node)) {
                appsOnly.add(node);
            }
        }
        return new ResourceLimitResult(appsOnly, true, nonAppCount, maxChildResources);
    }

    static final class ResourceLimitResult {
        final List<ArgoResourceNodeDto> resources;
        final boolean resourcesHidden;
        final int hiddenResourceCount;
        final int resourceLimit;

        ResourceLimitResult(
                List<ArgoResourceNodeDto> resources,
                boolean resourcesHidden,
                int hiddenResourceCount,
                int resourceLimit) {
            this.resources = resources;
            this.resourcesHidden = resourcesHidden;
            this.hiddenResourceCount = hiddenResourceCount;
            this.resourceLimit = resourceLimit;
        }
    }

    static void mergeUniqueNodes(
            Map<String, ArgoResourceNodeDto> mergedByKey,
            List<ArgoResourceNodeDto> incoming) {
        for (ArgoResourceNodeDto node : incoming) {
            if (mergedByKey.size() >= ArgoJsonParser.MAX_RESOURCE_NODES) {
                break;
            }
            mergedByKey.putIfAbsent(nodeKey(node), node);
        }
    }

    private static String nodeKey(ArgoResourceNodeDto node) {
        return node.getUid() != null
                ? "uid:" + node.getUid()
                : "name:" + safeTrim(node.getKind()) + ":" + safeTrim(node.getName());
    }

    private static String resolveSync(ArgoResourceNodeDto node, ArgoJsonParser.AppStatus appStatus) {
        if (node.getSyncStatus() != null && !node.getSyncStatus().isBlank()) {
            return node.getSyncStatus();
        }
        return appStatus != null ? appStatus.resolveSyncStatus(node) : null;
    }

    static String pickCombinedHealth(String current, String next) {
        if (next == null) return current;
        if (current == null) return next;
        return healthSeverity(next) > healthSeverity(current) ? next : current;
    }

    static String pickCombinedSync(String current, String next) {
        if (next == null) return current;
        if (current == null) return next;
        return syncSeverity(next) > syncSeverity(current) ? next : current;
    }

    private static boolean needsChildParentLink(
            List<String> parents, String childUid, Set<String> childTreeUids) {
        if (parents == null || parents.isEmpty()) {
            return true;
        }
        if (parents.contains(childUid)) {
            return false;
        }
        for (String p : parents) {
            if (childTreeUids.contains(p)) {
                return false;
            }
        }
        return true;
    }

    private static String findApplicationUid(List<ArgoResourceNodeDto> nodes, String appName) {
        for (ArgoResourceNodeDto node : nodes) {
            if (isApplication(node) && appName.equalsIgnoreCase(safeTrim(node.getName()))) {
                return node.getUid();
            }
        }
        return null;
    }

    private static boolean isApplication(ArgoResourceNodeDto node) {
        return node != null && "Application".equalsIgnoreCase(node.getKind());
    }

    private static ArgoResourceNodeDto withMetadata(
            ArgoResourceNodeDto src, String uid, List<String> parents, String appName, String syncStatus) {
        return new ArgoResourceNodeDto(
                uid,
                src.getGroup(),
                src.getKind(),
                src.getNamespace(),
                src.getName(),
                nonBlank(src.getAppName(), appName),
                nonBlank(syncStatus, src.getSyncStatus()),
                src.getHealthStatus(),
                src.getMessage(),
                parents);
    }

    private static int healthSeverity(String status) {
        switch (status.toLowerCase(java.util.Locale.ROOT)) {
            case "degraded":
                return 5;
            case "missing":
                return 4;
            case "progressing":
                return 3;
            case "unknown":
                return 2;
            case "suspended":
                return 1;
            default:
                return 0;
        }
    }

    private static int syncSeverity(String status) {
        switch (status.toLowerCase(java.util.Locale.ROOT)) {
            case "outofsync":
                return 2;
            case "unknown":
                return 1;
            default:
                return 0;
        }
    }

    private static String nonBlank(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value : fallback;
    }

    private static String safeTrim(String value) {
        return value != null ? value.trim() : "";
    }
}
