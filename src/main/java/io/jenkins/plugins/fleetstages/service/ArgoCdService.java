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
import java.util.concurrent.atomic.LongAdder;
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
    public static final long ACTIVE_CACHE_TTL_MILLIS = 5_000L;
    private static final long COLD_MISS_WAIT_MILLIS = 1_500L;
    private static final long CHILD_EXPANSION_BUDGET_MILLIS = 4_000L;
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
    private static final LongAdder CACHE_HITS = new LongAdder();
    private static final LongAdder CACHE_MISSES = new LongAdder();
    private static final ExecutorService REFRESH_EXECUTOR = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "fleet-stages-argocd-refresh");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService CHILD_FETCH_EXECUTOR = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "fleet-stages-argocd-child-fetch");
        t.setDaemon(true);
        return t;
    });

    private ArgoCdService() {
    }

    public static void clearCache() {
        CACHE.clear();
        IN_FLIGHT.clear();
        CIRCUIT_OPEN_UNTIL.clear();
        CACHE_HITS.reset();
        CACHE_MISSES.reset();
    }

    public static int cacheSize() {
        return CACHE.size();
    }

    public static int maxCacheEntries() {
        return MAX_CACHE_ENTRIES;
    }

    public static int inFlightCount() {
        return IN_FLIGHT.size();
    }

    public static long cacheHitCount() {
        return CACHE_HITS.sum();
    }

    public static long cacheMissCount() {
        return CACHE_MISSES.sum();
    }

    public static void openCircuitForTest(String serverUrl, long durationMillis) {
        if (serverUrl != null && !serverUrl.isBlank()) {
            CIRCUIT_OPEN_UNTIL.put(serverUrl.trim(), System.currentTimeMillis() + Math.max(1L, durationMillis));
        }
    }

    public static List<ClusterDiagnostic> getClusterDiagnostics() {
        long now = System.currentTimeMillis();
        FleetStagesConfiguration cfg = Jenkins.getInstanceOrNull() != null ? FleetStagesConfiguration.get() : null;
        List<ArgoClusterConfig> configured = cfg != null ? cfg.getArgoClusters() : Collections.emptyList();
        List<ClusterDiagnostic> out = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();
        for (ArgoClusterConfig c : configured) {
            if (c == null) continue;
            String name = c.getClusterName() != null ? c.getClusterName().trim() : "";
            String url = c.getServerUrl() != null ? c.getServerUrl().trim() : "";
            seenUrls.add(url);
            Long until = CIRCUIT_OPEN_UNTIL.get(url);
            long rem = (until != null && until > now) ? (until - now) : 0L;
            out.add(new ClusterDiagnostic(name, url, rem > 0L, rem));
        }
        for (Map.Entry<String, Long> e : CIRCUIT_OPEN_UNTIL.entrySet()) {
            if (seenUrls.contains(e.getKey())) continue;
            long rem = (e.getValue() != null && e.getValue() > now) ? (e.getValue() - now) : 0L;
            if (rem > 0L) {
                out.add(new ClusterDiagnostic(e.getKey(), e.getKey(), true, rem));
            }
        }
        return out;
    }

    public static final class ClusterDiagnostic {
        private final String name;
        private final String serverUrl;
        private final boolean circuitOpen;
        private final long openRemainingMs;

        public ClusterDiagnostic(String name, String serverUrl, boolean circuitOpen, long openRemainingMs) {
            this.name = name != null ? name : "";
            this.serverUrl = serverUrl != null ? serverUrl : "";
            this.circuitOpen = circuitOpen;
            this.openRemainingMs = Math.max(0L, openRemainingMs);
        }

        public String getName() {
            return name;
        }

        public String getServerUrl() {
            return serverUrl;
        }

        public boolean isCircuitOpen() {
            return circuitOpen;
        }

        public long getOpenRemainingMs() {
            return openRemainingMs;
        }
    }

    /**
     * Enriches {@code dto} with live Argo CD status if {@code argoClusterName} and {@code argoAppName}
     * match a configured {@link ArgoClusterConfig} and the target Argo stage is {@code RUNNING} or
     * terminal (or the whole run has finished when no Argo stage is present).
     */
    public static void enrichRun(WorkflowRun run, RunGraphDto dto) {
        if (dto == null || dto.getArgoClusterName() == null || dto.getArgoAppName() == null) {
            return;
        }
        StageNodeDto anchor = findAnchorStage(dto.getStages(), dto.getArgoStageName());
        if (!shouldEnrichRun(run, dto, anchor)) {
            return;
        }
        long cacheTtlMillis = (anchor != null && isRunningStageStatus(anchor.getStatus()))
                ? ACTIVE_CACHE_TTL_MILLIS
                : DEFAULT_CACHE_TTL_MILLIS;
        ArgoStatusDto status = fetchStatus(
                dto.getArgoClusterName(), dto.getArgoAppName(), dto.getArgoChildApps(), run, cacheTtlMillis);
        if (status != null) {
            dto.setArgoCd(status);
        }
    }

    /**
     * Returns true once the anchor Argo stage is {@code RUNNING} or reaches a terminal state, or after
     * the whole run finishes if no explicit/matched Argo stage exists.
     */
    static boolean shouldEnrichRun(WorkflowRun run, RunGraphDto dto) {
        if (dto == null) {
            return false;
        }
        return shouldEnrichRun(run, dto, findAnchorStage(dto.getStages(), dto.getArgoStageName()));
    }

    private static boolean shouldEnrichRun(WorkflowRun run, RunGraphDto dto, StageNodeDto anchor) {
        if (anchor != null) {
            return isEnrichableStageStatus(anchor.getStatus());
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

    private static boolean isRunningStageStatus(String status) {
        return status != null && "RUNNING".equalsIgnoreCase(status.trim());
    }

    private static boolean isEnrichableStageStatus(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "RUNNING":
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
        return testConnection(serverUrl, credentialsId, ignoreTls, null);
    }

    /**
     * Tests connectivity, optional custom PEM CA / TLS validation, and Bearer token authentication (#A24, #A27).
     */
    public static FormValidation testConnection(
            String serverUrl, String credentialsId, boolean ignoreTls, String caCertificatePem) {
        String normalizedUrl = serverUrl != null ? serverUrl.trim() : "";
        while (normalizedUrl.endsWith("/")) {
            normalizedUrl = normalizedUrl.substring(0, normalizedUrl.length() - 1);
        }
        String urlError = ArgoHttpSupport.validateServerUrl(normalizedUrl);
        if (urlError != null) {
            return FormValidation.error(urlError);
        }
        if (!ignoreTls) {
            String pemError = ArgoHttpSupport.validateCaCertificatePem(caCertificatePem);
            if (pemError != null) {
                return FormValidation.error(pemError);
            }
        }

        String trimmedCredId = credentialsId != null ? credentialsId.trim() : "";
        String bearerToken = resolveBearerToken(trimmedCredId, null);
        if (!trimmedCredId.isEmpty() && (bearerToken == null || bearerToken.isBlank())) {
            return FormValidation.error("Bearer token credential '" + trimmedCredId + "' was not found or is empty.");
        }

        String userInfoUrl = normalizedUrl + "/api/v1/session/userinfo";
        HttpClient client = ArgoHttpSupport.getClient(ignoreTls, caCertificatePem);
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
        return fetchStatus(clusterName, appName, childAppsRaw, contextRun, DEFAULT_CACHE_TTL_MILLIS);
    }

    static ArgoStatusDto fetchStatus(
            String clusterName,
            String appName,
            String childAppsRaw,
            Run<?, ?> contextRun,
            long cacheTtlMillis) {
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
        String urlError = ArgoHttpSupport.validateServerUrl(cluster.getServerUrl());
        if (urlError != null) {
            return errorDto(normalizedApps, cluster, urlError);
        }
        String token = resolveBearerToken(cluster.getCredentialsId(), contextRun);
        String credScopeDigest = (token != null && !token.isBlank())
                ? ArgoHttpSupport.sha256Hex(cluster.getCredentialsId() + ":" + token).substring(0, 12)
                : "anon";

        String normalizedChildFilter = String.join(",", childAppFilter);
        String cacheKey = cluster.getServerUrl() + "|" + clusterName.trim()
                + "|" + normalizedApps + "|" + normalizedChildFilter
                + "|" + hideOverLimit + "|" + maxChildResources
                + "|" + credScopeDigest;
        long now = System.currentTimeMillis();
        CacheEntry cached = CACHE.get(cacheKey);
        if (cached != null && (now - cached.timestampMillis) < cacheTtlMillis) {
            CACHE_HITS.increment();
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

        String eventScope = (contextRun != null && contextRun.getParent() != null)
                ? contextRun.getParent().getFullName() : "";

        // Stale-While-Revalidate: return stale cached value immediately and refresh in background.
        if (cached != null) {
            CACHE_HITS.increment();
            triggerRefreshAsync(
                    cacheKey, circuitKey, eventScope, cluster, rootApps, normalizedApps,
                    childAppFilter, hideOverLimit, maxChildResources, token);
            return cached.value;
        }

        // Cold cache miss: single-flight deduplication with bounded HTTP-thread wait.
        CACHE_MISSES.increment();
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
            // Respect folder/item credential scope; never fall back to ACL.SYSTEM2 global lookup (#A25).
            creds = CredentialsProvider.findCredentialById(credentialsId, StringCredentials.class, contextRun);
        } else if (Jenkins.getInstanceOrNull() != null) {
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
        HttpClient client = ArgoHttpSupport.getClient(cluster.isIgnoreTls(), cluster.getCaCertificatePem());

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

        List<ArgoResourceNodeDto> targets = new ArrayList<>();
        for (ArgoResourceNodeDto childApp : childApps) {
            if (targets.size() >= ArgoAppTreeMerger.MAX_CHILD_APPS) {
                break;
            }
            String childName = childApp.getName() != null ? childApp.getName().trim() : "";
            if (childName.isEmpty() || !seenNames.add(childName.toLowerCase(Locale.ROOT))) {
                continue;
            }
            targets.add(childApp);
        }
        if (targets.isEmpty()) {
            return new ChildExpansionSummary(null, null, null, 0);
        }

        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CHILD_EXPANSION_BUDGET_MILLIS);
        List<CompletableFuture<ChildFetchResult>> futures = new ArrayList<>(targets.size());
        for (ArgoResourceNodeDto childApp : targets) {
            futures.add(CompletableFuture.supplyAsync(
                    () -> fetchSingleChild(client, serverUrl, bearerToken, childApp, deadlineNanos),
                    CHILD_FETCH_EXECUTOR));
        }

        String combinedSync = null;
        String combinedHealth = null;
        String firstRevision = null;
        int matchedCount = 0;

        for (int i = 0; i < futures.size(); i++) {
            CompletableFuture<ChildFetchResult> future = futures.get(i);
            long remainingMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
            ChildFetchResult result = null;
            try {
                result = future.get(remainingMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                future.cancel(true);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                future.cancel(true);
                break;
            } catch (ExecutionException ex) {
                LOGGER.log(Level.FINE, "Parallel child Argo CD fetch failed", ex);
            }

            ArgoResourceNodeDto childApp = targets.get(i);
            matchedCount++;
            if (result != null && result.childStatus != null) {
                ArgoAppTreeMerger.updateChildAppNode(mergedByKey, childApp, result.childStatus);
                combinedSync = ArgoAppTreeMerger.pickCombinedSync(combinedSync, result.childStatus.syncStatus);
                combinedHealth = ArgoAppTreeMerger.pickCombinedHealth(combinedHealth, result.childStatus.healthStatus);
                if (firstRevision == null) {
                    firstRevision = result.childStatus.revision;
                }
            } else {
                combinedSync = ArgoAppTreeMerger.pickCombinedSync(combinedSync, childApp.getSyncStatus());
                combinedHealth = ArgoAppTreeMerger.pickCombinedHealth(combinedHealth, childApp.getHealthStatus());
            }
            if (result != null && result.preparedNodes != null
                    && mergedByKey.size() < ArgoJsonParser.MAX_RESOURCE_NODES) {
                ArgoAppTreeMerger.mergeUniqueNodes(mergedByKey, result.preparedNodes);
            }
        }
        return new ChildExpansionSummary(combinedSync, combinedHealth, firstRevision, matchedCount);
    }

    private static ChildFetchResult fetchSingleChild(
            HttpClient client,
            String serverUrl,
            String bearerToken,
            ArgoResourceNodeDto childApp,
            long deadlineNanos) {
        if (System.nanoTime() >= deadlineNanos) {
            return null;
        }
        String childName = childApp.getName().trim();
        String childAppUrl = ArgoHttpSupport.buildAppUrl(serverUrl, childName);
        String childTreeUrl = childAppUrl + "/resource-tree";
        try {
            ArgoJsonParser.AppStatus childStatus = null;
            HttpResponse<String> childAppResp = ArgoHttpSupport.sendGet(client, childAppUrl, bearerToken);
            if (childAppResp.statusCode() >= 200 && childAppResp.statusCode() < 300) {
                childStatus = ArgoJsonParser.parseApplicationStatus(childAppResp.body());
            }
            List<ArgoResourceNodeDto> prepared = null;
            if (System.nanoTime() < deadlineNanos) {
                HttpResponse<String> childResp = ArgoHttpSupport.sendGet(client, childTreeUrl, bearerToken);
                if (childResp.statusCode() >= 200 && childResp.statusCode() < 300) {
                    List<ArgoResourceNodeDto> childNodes = ArgoJsonParser.parseResourceTree(childResp.body());
                    prepared = ArgoAppTreeMerger.prepareChildTree(childApp, childStatus, childNodes);
                }
            }
            return new ChildFetchResult(childStatus, prepared);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "Child Argo CD tree query failed for " + childName, ex);
            return null;
        }
    }

    private static final class ChildFetchResult {
        private final ArgoJsonParser.AppStatus childStatus;
        private final List<ArgoResourceNodeDto> preparedNodes;

        private ChildFetchResult(ArgoJsonParser.AppStatus childStatus, List<ArgoResourceNodeDto> preparedNodes) {
            this.childStatus = childStatus;
            this.preparedNodes = preparedNodes;
        }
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
