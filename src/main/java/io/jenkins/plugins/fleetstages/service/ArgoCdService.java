package io.jenkins.plugins.fleetstages.service;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.domains.DomainRequirement;
import hudson.model.Run;
import hudson.security.ACL;
import hudson.util.FormValidation;
import io.jenkins.plugins.fleetstages.config.ArgoClusterConfig;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import io.jenkins.plugins.fleetstages.model.ArgoStatusDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLHandshakeException;
import jenkins.model.Jenkins;
import net.sf.json.JSONException;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.plaincredentials.StringCredentials;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Fetches live Argo CD application sync/health status and Kubernetes resource trees
 * (including comma-separated apps and App of Apps depth-1 expansion)
 * using configured {@link ArgoClusterConfig} clusters and Jenkins {@link StringCredentials}.
 */
public final class ArgoCdService {

    public static final long DEFAULT_CACHE_TTL_MILLIS = 15_000L;
    private static final long COLD_MISS_WAIT_MILLIS = 1_500L;
    private static final long CIRCUIT_OPEN_MILLIS = 30_000L;
    private static final int MAX_CACHE_ENTRIES = 500;
    private static final Logger LOGGER = Logger.getLogger(ArgoCdService.class.getName());
    private static final Map<String, CacheEntry> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });
    private static final ConcurrentHashMap<String, CompletableFuture<ArgoStatusDto>> IN_FLIGHT = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> CIRCUIT_OPEN_UNTIL = new ConcurrentHashMap<>();
    private static final ExecutorService REFRESH_EXECUTOR = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "fleet-stages-argocd-refresh");
        t.setDaemon(true);
        return t;
    });

    private ArgoCdService() {
    }

    public static void clearCache() {
        CACHE.clear();
        IN_FLIGHT.clear();
        CIRCUIT_OPEN_UNTIL.clear();
    }

    /**
     * Enriches {@code dto} with live Argo CD status if {@code argoClusterName} and {@code argoAppName}
     * match a configured {@link ArgoClusterConfig} and the target Argo stage (or whole run when no Argo
     * stage is present) has finished.
     */
    public static void enrichRun(WorkflowRun run, RunGraphDto dto) {
        if (dto == null || dto.getArgoClusterName() == null || dto.getArgoAppName() == null) {
            return;
        }
        if (!shouldEnrichRun(run, dto)) {
            return;
        }
        ArgoStatusDto status = fetchStatus(
                dto.getArgoClusterName(), dto.getArgoAppName(), dto.getArgoChildApps(), run);
        if (status != null) {
            dto.setArgoCd(status);
        }
    }

    /**
     * Returns true only after the anchor Argo stage reaches a terminal state, or after the whole run
     * finishes if no explicit/matched Argo stage exists.
     */
    static boolean shouldEnrichRun(WorkflowRun run, RunGraphDto dto) {
        if (dto == null) {
            return false;
        }
        StageNodeDto anchor = findAnchorStage(dto.getStages(), dto.getArgoStageName());
        if (anchor != null) {
            return isTerminalStageStatus(anchor.getStatus());
        }
        boolean runBuilding = dto.isBuilding() || (run != null && run.isBuilding());
        return !runBuilding;
    }

    private static StageNodeDto findAnchorStage(List<StageNodeDto> stages, String argoStageName) {
        if (stages == null || stages.isEmpty()) {
            return null;
        }
        String needle = argoStageName != null ? argoStageName.trim() : "";
        if (!needle.isEmpty()) {
            for (int i = stages.size() - 1; i >= 0; i--) {
                StageNodeDto st = stages.get(i);
                if (st != null && st.getName() != null && st.getName().trim().equalsIgnoreCase(needle)) {
                    return st;
                }
            }
            return null;
        }
        for (int i = stages.size() - 1; i >= 0; i--) {
            StageNodeDto st = stages.get(i);
            if (st == null) continue;
            if ("argo".equalsIgnoreCase(st.getIconHint())
                    || (st.getName() != null && st.getName().toLowerCase(Locale.ROOT).contains("argo"))) {
                return st;
            }
        }
        return null;
    }

    private static boolean isTerminalStageStatus(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "SUCCESS":
            case "UNSTABLE":
            case "FAILED":
            case "ABORTED":
            case "SKIPPED":
                return true;
            default:
                return false;
        }
    }

    /**
     * Tests connectivity, TLS validation, and Bearer token authentication against {@code /api/v1/session/userinfo}.
     */
    public static FormValidation testConnection(String serverUrl, String credentialsId, boolean ignoreTls) {
        String normalizedUrl = serverUrl != null ? serverUrl.trim() : "";
        while (normalizedUrl.endsWith("/")) {
            normalizedUrl = normalizedUrl.substring(0, normalizedUrl.length() - 1);
        }
        if (normalizedUrl.isEmpty()) {
            return FormValidation.error("Argo CD Server URL is required.");
        }
        try {
            URI uri = URI.create(normalizedUrl);
            String scheme = uri.getScheme();
            if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getHost().isBlank()) {
                return FormValidation.error("Invalid Argo CD Server URL: must be http(s)://host[:port].");
            }
        } catch (IllegalArgumentException ex) {
            return FormValidation.error("Invalid Argo CD Server URL: " + ex.getMessage());
        }

        String trimmedCredId = credentialsId != null ? credentialsId.trim() : "";
        String bearerToken = resolveBearerToken(trimmedCredId, null);
        if (!trimmedCredId.isEmpty() && (bearerToken == null || bearerToken.isBlank())) {
            return FormValidation.error("Bearer token credential '" + trimmedCredId + "' was not found or is empty.");
        }

        String userInfoUrl = normalizedUrl + "/api/v1/session/userinfo";
        HttpClient client = ArgoHttpSupport.getClient(ignoreTls);
        try {
            HttpResponse<String> resp = ArgoHttpSupport.sendGet(client, userInfoUrl, bearerToken);
            int status = resp.statusCode();
            if (status >= 200 && status < 300) {
                return validateUserInfoResponse(resp.body());
            }
            if (status == 401 || status == 403) {
                return FormValidation.error(
                        "Authentication failed (HTTP " + status + "). Check Bearer Token credential and RBAC permissions.");
            }
            return FormValidation.error("Argo CD returned HTTP " + status + " from /api/v1/session/userinfo.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return FormValidation.error("Connection test interrupted.");
        } catch (SSLHandshakeException ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : "SSL handshake failed";
            return FormValidation.error(
                    "TLS/SSL error: " + msg + " (enable 'Ignore TLS Certificate Errors' for self-signed certs).");
        } catch (IOException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "Argo CD connection test failed for " + normalizedUrl, ex);
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            if (ex.getCause() instanceof SSLHandshakeException) {
                return FormValidation.error(
                        "TLS/SSL error: " + msg + " (enable 'Ignore TLS Certificate Errors' for self-signed certs).");
            }
            return FormValidation.error("Connection failed: " + msg);
        }
    }

    private static FormValidation validateUserInfoResponse(String body) {
        if (body == null || body.isBlank()) {
            return FormValidation.ok("Connection successful (HTTP 200).");
        }
        try {
            JSONObject json = JSONObject.fromObject(body);
            if (json.has("loggedIn") && !json.optBoolean("loggedIn", false)) {
                return FormValidation.warning(
                        "Connected to Argo CD, but session is not authenticated (loggedIn=false).");
            }
            String username = json.optString("username", "").trim();
            if (!username.isEmpty()) {
                return FormValidation.ok("Connection successful (authenticated as " + username + ").");
            }
            return FormValidation.ok("Connection successful (HTTP 200).");
        } catch (JSONException ex) {
            return FormValidation.ok("Connection successful (HTTP 200).");
        }
    }

    /**
     * Fetches (or returns 15s cached) Argo CD status and resource tree for {@code clusterName} / {@code appName}.
     */
    public static ArgoStatusDto fetchStatus(String clusterName, String appName, Run<?, ?> contextRun) {
        return fetchStatus(clusterName, appName, null, contextRun);
    }

    /**
     * Fetches (or returns 15s cached) Argo CD status and resource tree for {@code clusterName} / {@code appName},
     * optionally filtering App of Apps child expansion to {@code childAppsRaw} (comma-separated).
     */
    public static ArgoStatusDto fetchStatus(
            String clusterName, String appName, String childAppsRaw, Run<?, ?> contextRun) {
        if (clusterName == null || clusterName.isBlank() || appName == null || appName.isBlank()) {
            return null;
        }
        List<String> rootApps = ArgoAppTreeMerger.parseAppNames(appName);
        if (rootApps.isEmpty()) {
            return null;
        }
        FleetStagesConfiguration cfg = Jenkins.getInstanceOrNull() != null
                ? FleetStagesConfiguration.get() : null;
        ArgoClusterConfig cluster = cfg != null ? cfg.findClusterByName(clusterName) : null;
        if (cluster == null || cluster.getServerUrl() == null || cluster.getServerUrl().isBlank()) {
            return null;
        }

        Set<String> childAppFilter = ArgoAppTreeMerger.parseChildAppFilter(childAppsRaw);
        boolean hideOverLimit = cfg.isHideArgoChildResourcesOverLimit();
        int maxChildResources = cfg.getMaxArgoChildResources();

        String normalizedApps = String.join(",", rootApps);
        String normalizedChildFilter = String.join(",", childAppFilter);
        String cacheKey = cluster.getServerUrl() + "|" + clusterName.trim()
                + "|" + normalizedApps + "|" + normalizedChildFilter
                + "|" + hideOverLimit + "|" + maxChildResources;
        long now = System.currentTimeMillis();
        CacheEntry cached = CACHE.get(cacheKey);
        if (cached != null && (now - cached.timestampMillis) < DEFAULT_CACHE_TTL_MILLIS) {
            return cached.value;
        }

        String circuitKey = cluster.getServerUrl();
        Long openUntil = CIRCUIT_OPEN_UNTIL.get(circuitKey);
        if (openUntil != null && now < openUntil) {
            if (cached != null) {
                return cached.value;
            }
            return errorDto(normalizedApps, cluster, "Argo CD circuit breaker open (cluster temporarily unreachable)");
        }

        String token = resolveBearerToken(cluster.getCredentialsId(), contextRun);
        String eventScope = (contextRun != null && contextRun.getParent() != null)
                ? contextRun.getParent().getFullName() : "";

        // Stale-While-Revalidate: return stale cached value immediately and refresh in background.
        if (cached != null) {
            triggerRefreshAsync(
                    cacheKey, circuitKey, eventScope, cluster, rootApps, normalizedApps,
                    childAppFilter, hideOverLimit, maxChildResources, token);
            return cached.value;
        }

        // Cold cache miss: single-flight deduplication with bounded HTTP-thread wait.
        CompletableFuture<ArgoStatusDto> future = triggerRefreshAsync(
                cacheKey, circuitKey, eventScope, cluster, rootApps, normalizedApps,
                childAppFilter, hideOverLimit, maxChildResources, token);
        try {
            return future.get(COLD_MISS_WAIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException ex) {
            return null;
        }
    }

    private static CompletableFuture<ArgoStatusDto> triggerRefreshAsync(
            String cacheKey,
            String circuitKey,
            String eventScope,
            ArgoClusterConfig cluster,
            List<String> rootApps,
            String normalizedApps,
            Set<String> childAppFilter,
            boolean hideOverLimit,
            int maxChildResources,
            String token) {
        return IN_FLIGHT.computeIfAbsent(cacheKey, k -> CompletableFuture.supplyAsync(() -> {
            try {
                ArgoStatusDto fresh = queryArgoCluster(
                        cluster, rootApps, normalizedApps, childAppFilter, hideOverLimit, maxChildResources, token);
                if (fresh != null && fresh.getError() != null
                        && (fresh.getResources() == null || fresh.getResources().isEmpty())) {
                    CIRCUIT_OPEN_UNTIL.put(circuitKey, System.currentTimeMillis() + CIRCUIT_OPEN_MILLIS);
                } else {
                    CIRCUIT_OPEN_UNTIL.remove(circuitKey);
                }
                CACHE.put(cacheKey, new CacheEntry(fresh, System.currentTimeMillis()));
                FleetEventBus.get().publish(eventScope);
                return fresh;
            } finally {
                IN_FLIGHT.remove(cacheKey);
            }
        }, REFRESH_EXECUTOR));
    }

    private static String resolveBearerToken(String credentialsId, Run<?, ?> contextRun) {
        if (credentialsId == null || credentialsId.isBlank()) {
            return null;
        }
        StringCredentials creds = null;
        if (contextRun != null) {
            creds = CredentialsProvider.findCredentialById(credentialsId, StringCredentials.class, contextRun);
        }
        if (creds == null && Jenkins.getInstanceOrNull() != null) {
            for (StringCredentials c : CredentialsProvider.lookupCredentialsInItemGroup(
                    StringCredentials.class, Jenkins.get(), ACL.SYSTEM2,
                    Collections.<DomainRequirement>emptyList())) {
                if (credentialsId.equals(c.getId())) {
                    creds = c;
                    break;
                }
            }
        }
        return creds != null ? creds.getSecret().getPlainText() : null;
    }

    private static ArgoStatusDto queryArgoCluster(
            ArgoClusterConfig cluster,
            List<String> rootApps,
            String displayAppName,
            Set<String> childAppFilter,
            boolean hideOverLimit,
            int maxChildResources,
            String bearerToken) {
        String serverUrl = cluster.getServerUrl();
        HttpClient client = ArgoHttpSupport.getClient(cluster.isIgnoreTls());

        String syncStatus = null;
        String healthStatus = null;
        String revision = null;
        String firstError = null;
        int succeededRoots = 0;

        Map<String, ArgoResourceNodeDto> mergedByKey = new LinkedHashMap<>();
        List<ArgoResourceNodeDto> childAppsToExpand = new ArrayList<>();

        for (String rootApp : rootApps) {
            String appUrl = ArgoHttpSupport.buildAppUrl(serverUrl, rootApp);
            String treeUrl = appUrl + "/resource-tree";
            try {
                HttpResponse<String> appResp = ArgoHttpSupport.sendGet(client, appUrl, bearerToken);
                if (appResp.statusCode() < 200 || appResp.statusCode() >= 300) {
                    if (firstError == null) {
                        firstError = "Argo CD HTTP " + appResp.statusCode();
                    }
                    continue;
                }
                succeededRoots++;
                ArgoJsonParser.AppStatus appStatus = ArgoJsonParser.parseApplicationStatus(appResp.body());
                syncStatus = ArgoAppTreeMerger.pickCombinedSync(syncStatus, appStatus.syncStatus);
                healthStatus = ArgoAppTreeMerger.pickCombinedHealth(healthStatus, appStatus.healthStatus);
                if (revision == null) {
                    revision = appStatus.revision;
                }

                HttpResponse<String> treeResp = ArgoHttpSupport.sendGet(client, treeUrl, bearerToken);
                String treeBody = (treeResp.statusCode() >= 200 && treeResp.statusCode() < 300)
                        ? treeResp.body() : null;
                List<ArgoResourceNodeDto> parsed = ArgoJsonParser.parseResourceTree(treeBody);
                List<ArgoResourceNodeDto> prepared = ArgoAppTreeMerger.prepareRootTree(
                        rootApp, appStatus, parsed, childAppFilter, childAppsToExpand);
                ArgoAppTreeMerger.mergeUniqueNodes(mergedByKey, prepared);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return errorDto(displayAppName, cluster, "Argo CD request interrupted");
            } catch (IOException | RuntimeException ex) {
                LOGGER.log(Level.FINE, "Argo CD query failed for " + rootApp, ex);
                if (firstError == null) {
                    String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                    firstError = "Argo CD error: " + msg;
                }
            }
        }

        if (succeededRoots == 0) {
            return errorDto(displayAppName, cluster, firstError != null ? firstError : "Argo CD query failed");
        }

        ChildExpansionSummary childSummary = expandChildApps(
                client, serverUrl, bearerToken, rootApps, childAppsToExpand, !childAppFilter.isEmpty(), mergedByKey);

        if (!childAppFilter.isEmpty() && childSummary.matchedCount > 0) {
            if (childSummary.syncStatus != null) {
                syncStatus = childSummary.syncStatus;
            }
            if (childSummary.healthStatus != null) {
                healthStatus = childSummary.healthStatus;
            }
            if (childSummary.revision != null) {
                revision = childSummary.revision;
            }
        }

        ArgoAppTreeMerger.ResourceLimitResult limited = ArgoAppTreeMerger.applyResourceLimit(
                new ArrayList<>(mergedByKey.values()), hideOverLimit, maxChildResources);

        return new ArgoStatusDto(
                displayAppName,
                cluster.getClusterName(),
                serverUrl,
                syncStatus,
                healthStatus,
                revision,
                null,
                limited.resources,
                limited.resourcesHidden,
                limited.hiddenResourceCount,
                limited.resourceLimit);
    }

    private static ChildExpansionSummary expandChildApps(
            HttpClient client,
            String serverUrl,
            String bearerToken,
            List<String> rootApps,
            List<ArgoResourceNodeDto> childApps,
            boolean filteredSelection,
            Map<String, ArgoResourceNodeDto> mergedByKey) {
        if (childApps.isEmpty() || mergedByKey.size() >= ArgoJsonParser.MAX_RESOURCE_NODES) {
            return new ChildExpansionSummary(null, null, null, 0);
        }
        Set<String> seenNames = new HashSet<>();
        for (String rootApp : rootApps) {
            seenNames.add(rootApp.toLowerCase(Locale.ROOT));
        }
        int fetchedChildren = 0;
        String combinedSync = null;
        String combinedHealth = null;
        String firstRevision = null;
        int matchedCount = 0;

        for (ArgoResourceNodeDto childApp : childApps) {
            if (fetchedChildren >= ArgoAppTreeMerger.MAX_CHILD_APPS
                    || mergedByKey.size() >= ArgoJsonParser.MAX_RESOURCE_NODES) {
                break;
            }
            String childName = childApp.getName() != null ? childApp.getName().trim() : "";
            if (childName.isEmpty() || !seenNames.add(childName.toLowerCase(Locale.ROOT))) {
                continue;
            }
            fetchedChildren++;
            matchedCount++;
            String childAppUrl = ArgoHttpSupport.buildAppUrl(serverUrl, childName);
            String childTreeUrl = childAppUrl + "/resource-tree";
            try {
                ArgoJsonParser.AppStatus childStatus = null;
                HttpResponse<String> childAppResp = ArgoHttpSupport.sendGet(client, childAppUrl, bearerToken);
                if (childAppResp.statusCode() >= 200 && childAppResp.statusCode() < 300) {
                    childStatus = ArgoJsonParser.parseApplicationStatus(childAppResp.body());
                    ArgoAppTreeMerger.updateChildAppNode(mergedByKey, childApp, childStatus);
                    combinedSync = ArgoAppTreeMerger.pickCombinedSync(combinedSync, childStatus.syncStatus);
                    combinedHealth = ArgoAppTreeMerger.pickCombinedHealth(combinedHealth, childStatus.healthStatus);
                    if (firstRevision == null) {
                        firstRevision = childStatus.revision;
                    }
                } else {
                    combinedSync = ArgoAppTreeMerger.pickCombinedSync(combinedSync, childApp.getSyncStatus());
                    combinedHealth = ArgoAppTreeMerger.pickCombinedHealth(combinedHealth, childApp.getHealthStatus());
                }

                HttpResponse<String> childResp = ArgoHttpSupport.sendGet(client, childTreeUrl, bearerToken);
                if (childResp.statusCode() >= 200 && childResp.statusCode() < 300) {
                    List<ArgoResourceNodeDto> childNodes = ArgoJsonParser.parseResourceTree(childResp.body());
                    List<ArgoResourceNodeDto> prepared = ArgoAppTreeMerger.prepareChildTree(
                            childApp, childStatus, childNodes);
                    ArgoAppTreeMerger.mergeUniqueNodes(mergedByKey, prepared);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return new ChildExpansionSummary(combinedSync, combinedHealth, firstRevision, matchedCount);
            } catch (IOException | RuntimeException ex) {
                LOGGER.log(Level.FINE, "Child Argo CD tree query failed for " + childName, ex);
            }
        }
        return new ChildExpansionSummary(combinedSync, combinedHealth, firstRevision, matchedCount);
    }

    private static final class ChildExpansionSummary {
        private final String syncStatus;
        private final String healthStatus;
        private final String revision;
        private final int matchedCount;

        private ChildExpansionSummary(String syncStatus, String healthStatus, String revision, int matchedCount) {
            this.syncStatus = syncStatus;
            this.healthStatus = healthStatus;
            this.revision = revision;
            this.matchedCount = matchedCount;
        }
    }

    private static ArgoStatusDto errorDto(String appName, ArgoClusterConfig cluster, String error) {
        return new ArgoStatusDto(
                appName, cluster.getClusterName(), cluster.getServerUrl(),
                null, null, null, error, Collections.emptyList());
    }

    private static final class CacheEntry {
        private final ArgoStatusDto value;
        private final long timestampMillis;

        private CacheEntry(ArgoStatusDto value, long timestampMillis) {
            this.value = value;
            this.timestampMillis = timestampMillis;
        }
    }
}
