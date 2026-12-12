package io.jenkins.plugins.fleetstages.service;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.domains.DomainRequirement;
import hudson.model.Run;
import hudson.security.ACL;
import io.jenkins.plugins.fleetstages.config.ArgoClusterConfig;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.model.ArgoStatusDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.plaincredentials.StringCredentials;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Fetches live Argo CD application sync/health status and Kubernetes resource trees
 * using configured {@link ArgoClusterConfig} clusters and Jenkins {@link StringCredentials}.
 */
public final class ArgoCdService {

    public static final long DEFAULT_CACHE_TTL_MILLIS = 15_000L;
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(3);
    private static final Logger LOGGER = Logger.getLogger(ArgoCdService.class.getName());

    private static final ConcurrentHashMap<String, CacheEntry> CACHE = new ConcurrentHashMap<>();
    private static volatile HttpClient standardClient;
    private static volatile HttpClient insecureClient;

    private ArgoCdService() {
    }

    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Enriches {@code dto} with live Argo CD status if {@code argoClusterName} and {@code argoAppName}
     * match a configured {@link ArgoClusterConfig}.
     */
    public static void enrichRun(WorkflowRun run, RunGraphDto dto) {
        if (dto == null || dto.getArgoClusterName() == null || dto.getArgoAppName() == null) {
            return;
        }
        ArgoStatusDto status = fetchStatus(dto.getArgoClusterName(), dto.getArgoAppName(), run);
        if (status != null) {
            dto.setArgoCd(status);
        }
    }

    /**
     * Fetches (or returns 15s cached) Argo CD status and resource tree for {@code clusterName} / {@code appName}.
     */
    public static ArgoStatusDto fetchStatus(String clusterName, String appName, Run<?, ?> contextRun) {
        if (clusterName == null || clusterName.isBlank() || appName == null || appName.isBlank()) {
            return null;
        }
        FleetStagesConfiguration cfg = Jenkins.getInstanceOrNull() != null
                ? FleetStagesConfiguration.get() : null;
        ArgoClusterConfig cluster = cfg != null ? cfg.findClusterByName(clusterName) : null;
        if (cluster == null || cluster.getServerUrl() == null || cluster.getServerUrl().isBlank()) {
            return null;
        }

        String serverUrl = cluster.getServerUrl();
        String cacheKey = serverUrl + "|" + clusterName.trim() + "|" + appName.trim();
        long now = System.currentTimeMillis();
        CacheEntry cached = CACHE.get(cacheKey);
        if (cached != null && (now - cached.timestampMillis) < DEFAULT_CACHE_TTL_MILLIS) {
            return cached.value;
        }

        String token = resolveBearerToken(cluster.getCredentialsId(), contextRun);
        ArgoStatusDto fresh = queryArgoCluster(cluster, appName.trim(), token);
        CACHE.put(cacheKey, new CacheEntry(fresh, System.currentTimeMillis()));
        return fresh;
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
            ArgoClusterConfig cluster, String appName, String bearerToken) {
        String serverUrl = cluster.getServerUrl();
        String encodedApp = URLEncoder.encode(appName, StandardCharsets.UTF_8).replace("+", "%20");
        String appUrl = serverUrl + "/api/v1/applications/" + encodedApp;
        String treeUrl = appUrl + "/resource-tree";

        try {
            HttpClient client = getClient(cluster.isIgnoreTls());
            HttpResponse<String> appResp = sendGet(client, appUrl, bearerToken);
            if (appResp.statusCode() < 200 || appResp.statusCode() >= 300) {
                return errorDto(appName, cluster, "Argo CD HTTP " + appResp.statusCode());
            }
            HttpResponse<String> treeResp = sendGet(client, treeUrl, bearerToken);
            String treeBody = (treeResp.statusCode() >= 200 && treeResp.statusCode() < 300)
                    ? treeResp.body() : null;
            return ArgoJsonParser.parseApplicationAndTree(
                    appName, cluster.getClusterName(), serverUrl, appResp.body(), treeBody);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return errorDto(appName, cluster, "Argo CD request interrupted");
        } catch (IOException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "Argo CD query failed for " + appName, ex);
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            return errorDto(appName, cluster, "Argo CD error: " + msg);
        }
    }

    private static HttpResponse<String> sendGet(HttpClient client, String url, String bearerToken)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(HTTP_TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static ArgoStatusDto errorDto(String appName, ArgoClusterConfig cluster, String error) {
        return new ArgoStatusDto(
                appName, cluster.getClusterName(), cluster.getServerUrl(),
                null, null, null, error, Collections.emptyList());
    }

    private static HttpClient getClient(boolean ignoreTls) {
        if (!ignoreTls) {
            if (standardClient == null) {
                standardClient = HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
            }
            return standardClient;
        }
        if (insecureClient == null) {
            insecureClient = buildInsecureClient();
        }
        return insecureClient;
    }

    private static HttpClient buildInsecureClient() {
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new TrustAllManager()}, new SecureRandom());
            return HttpClient.newBuilder()
                    .connectTimeout(HTTP_TIMEOUT)
                    .sslContext(ctx)
                    .build();
        } catch (GeneralSecurityException ex) {
            LOGGER.log(Level.WARNING, "Failed to initialize insecure SSLContext", ex);
            return HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
        }
    }

    private static final class CacheEntry {
        private final ArgoStatusDto value;
        private final long timestampMillis;

        private CacheEntry(ArgoStatusDto value, long timestampMillis) {
            this.value = value;
            this.timestampMillis = timestampMillis;
        }
    }

    private static final class TrustAllManager extends X509ExtendedTrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {}
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {}
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {}
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {}
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        @Override
        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
