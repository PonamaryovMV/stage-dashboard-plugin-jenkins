package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private helper for parsing comma-separated Argo CD app names, linking root/child
 * {@code Application} nodes (App of Apps depth 1), and merging resource trees up to the node cap.
 */
final class ArgoAppTreeMerger {

    static final int MAX_ROOT_APPS = 5;
    static final int MAX_CHILD_APPS = 6;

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

    static List<ArgoResourceNodeDto> prepareRootTree(
            String rootAppName,
            ArgoJsonParser.AppStatus appStatus,
            List<ArgoResourceNodeDto> parsedNodes,
            List<ArgoResourceNodeDto> childAppsOut) {
        String rootUid = findApplicationUid(parsedNodes, rootAppName);
        boolean hasRootNode = rootUid != null;
        if (rootUid == null) {
            rootUid = "app:" + rootAppName;
        }

        List<ArgoResourceNodeDto> result = new ArrayList<>(parsedNodes.size() + 1);
        if (!hasRootNode) {
            result.add(new ArgoResourceNodeDto(
                    rootUid,
                    "Application",
                    rootAppName,
                    appStatus != null ? appStatus.healthStatus : null,
                    null,
                    Collections.emptyList()));
        }

        for (ArgoResourceNodeDto node : parsedNodes) {
            boolean isRootApp = isApplication(node) && rootAppName.equalsIgnoreCase(safeTrim(node.getName()));
            if (isRootApp) {
                String uid = nonBlank(node.getUid(), rootUid);
                result.add(withUidAndParents(node, uid, node.getParentUids()));
                continue;
            }
            List<String> parents = node.getParentUids().isEmpty()
                    ? List.of(rootUid)
                    : node.getParentUids();
            String uid = node.getUid();
            ArgoResourceNodeDto prepared = withUidAndParents(node, uid, parents);
            if (isApplication(node) && node.getName() != null) {
                String childUid = nonBlank(uid, node.getName());
                prepared = withUidAndParents(node, childUid, parents);
                childAppsOut.add(prepared);
            }
            result.add(prepared);
        }
        return result;
    }

    static List<ArgoResourceNodeDto> prepareChildTree(
            ArgoResourceNodeDto childApp,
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
            result.add(withUidAndParents(node, node.getUid(), parents));
        }
        return result;
    }

    static void mergeUniqueNodes(
            Map<String, ArgoResourceNodeDto> mergedByKey,
            List<ArgoResourceNodeDto> incoming) {
        for (ArgoResourceNodeDto node : incoming) {
            if (mergedByKey.size() >= ArgoJsonParser.MAX_RESOURCE_NODES) {
                break;
            }
            String key = node.getUid() != null
                    ? "uid:" + node.getUid()
                    : "name:" + safeTrim(node.getKind()) + ":" + safeTrim(node.getName());
            mergedByKey.putIfAbsent(key, node);
        }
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

    private static ArgoResourceNodeDto withUidAndParents(
            ArgoResourceNodeDto src, String uid, List<String> parents) {
        return new ArgoResourceNodeDto(
                uid, src.getKind(), src.getName(), src.getHealthStatus(), src.getMessage(), parents);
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
