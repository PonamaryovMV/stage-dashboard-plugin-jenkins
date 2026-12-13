package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.domains.Domain;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import hudson.util.Secret;
import io.jenkins.plugins.fleetstages.config.ArgoClusterConfig;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import io.jenkins.plugins.fleetstages.model.ArgoStatusDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.sf.json.JSONObject;
import org.htmlunit.Page;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

/**
 * Integration tests for {@link ArgoCdService} and {@code run.argoCd} JSON enrichment (FR-10).
 */
public class ArgoCdServiceTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void fetchesAndCachesArgoStatusAndCrashLoopResourceTree() throws Exception {
        AtomicInteger appHits = new AtomicInteger();
        AtomicInteger treeHits = new AtomicInteger();
        AtomicReference<String> seenAuth = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/applications/backend-api-prod/resource-tree", exchange -> {
            treeHits.incrementAndGet();
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String body = "{"
                    + "\"nodes\":["
                    + "{\"uid\":\"app-1\",\"kind\":\"Application\",\"name\":\"backend-api-prod\","
                    + "\"health\":{\"status\":\"Degraded\"},\"parentRefs\":[]},"
                    + "{\"uid\":\"svc-1\",\"kind\":\"Service\",\"name\":\"backend-api\","
                    + "\"health\":{\"status\":\"Healthy\"},\"parentRefs\":[{\"uid\":\"app-1\"}]},"
                    + "{\"uid\":\"dep-1\",\"kind\":\"Deployment\",\"name\":\"backend-api\","
                    + "\"health\":{\"status\":\"Degraded\",\"message\":\"MinimumReplicasUnavailable\"},"
                    + "\"parentRefs\":[{\"uid\":\"app-1\"}]},"
                    + "{\"uid\":\"rs-1\",\"kind\":\"ReplicaSet\",\"name\":\"backend-api-7f8b\","
                    + "\"health\":{\"status\":\"Progressing\"},\"parentRefs\":[{\"uid\":\"dep-1\"}]},"
                    + "{\"uid\":\"pod-1\",\"kind\":\"Pod\",\"name\":\"backend-api-7f8b-xyz\","
                    + "\"health\":{\"status\":\"Degraded\",\"message\":\"CrashLoopBackOff\"},"
                    + "\"parentRefs\":[{\"uid\":\"rs-1\"}]}"
                    + "]}";
            respondJson(exchange, 200, body);
        });
        server.createContext("/api/v1/applications/backend-api-prod", exchange -> {
            appHits.incrementAndGet();
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String body = "{\"status\":{\"sync\":{\"status\":\"Synced\",\"revision\":\"abc1234def\"},"
                    + "\"health\":{\"status\":\"Degraded\"}}}";
            respondJson(exchange, 200, body);
        });
        server.start();

        try {
            String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            StringCredentialsImpl creds = new StringCredentialsImpl(
                    CredentialsScope.GLOBAL,
                    "argo-prod-token",
                    "Argo Prod Token",
                    Secret.fromString("argo-secret-token-123"));
            CredentialsProvider.lookupStores(j.jenkins).iterator().next()
                    .addCredentials(Domain.global(), creds);

            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            assertNotNull(cfg);
            cfg.setArgoClusters(List.of(
                    new ArgoClusterConfig("prod", serverUrl + "/", "argo-prod-token", false)));
            assertNotNull(cfg.findClusterByName("PROD"));
            ArgoCdService.clearCache();

            Folder ac = j.createProject(Folder.class, "AC");
            Folder fp1 = ac.createProject(Folder.class, "FP-1");
            WorkflowJob job = fp1.createProject(WorkflowJob.class, "backend-api");
            job.setDefinition(new CpsFlowDefinition(
                    "env.FLEET_ARGOCD_CLUSTER = 'prod'\n"
                            + "env.FLEET_ARGOCD_APP = 'backend-api-prod'\n"
                            + "env.FLEET_ARGOCD_STAGE = 'Deploy Prod'\n"
                            + "stage('Deploy Prod') { echo 'deployed' }\n"
                            + "stage('DAST') { echo 'dast ok' }\n",
                    true));
            WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));

            RunGraphDto dto = StageTreeExtractor.extractRunGraph(run, "AC");
            assertEquals("prod", dto.getArgoClusterName());
            assertEquals("backend-api-prod", dto.getArgoAppName());
            assertEquals("Deploy Prod", dto.getArgoStageName());

            ArgoCdService.enrichRun(run, dto);
            ArgoStatusDto argo = dto.getArgoCd();
            assertNotNull(argo);
            assertEquals("backend-api-prod", argo.getAppName());
            assertEquals("prod", argo.getClusterName());
            assertEquals(serverUrl, argo.getServerUrl());
            assertEquals("Synced", argo.getSyncStatus());
            assertEquals("Degraded", argo.getHealthStatus());
            assertEquals("abc1234def", argo.getRevision());
            assertNull(argo.getError());
            assertEquals("Bearer argo-secret-token-123", seenAuth.get());

            List<ArgoResourceNodeDto> resources = argo.getResources();
            assertEquals(5, resources.size());
            ArgoResourceNodeDto svc = resources.stream()
                    .filter(r -> "Service".equals(r.getKind())).findFirst().orElseThrow();
            assertEquals("Healthy", svc.getHealthStatus());
            ArgoResourceNodeDto dep = resources.stream()
                    .filter(r -> "Deployment".equals(r.getKind())).findFirst().orElseThrow();
            assertEquals("Degraded", dep.getHealthStatus());
            ArgoResourceNodeDto pod = resources.stream()
                    .filter(r -> "Pod".equals(r.getKind())).findFirst().orElseThrow();
            assertEquals("Degraded", pod.getHealthStatus());
            assertEquals("CrashLoopBackOff", pod.getMessage());
            assertEquals(List.of("rs-1"), pod.getParentUids());

            assertEquals(1, appHits.get());
            assertEquals(1, treeHits.get());

            // Cached response does not re-query Argo CD within 15s TTL
            ArgoCdService.enrichRun(run, dto);
            assertEquals(1, appHits.get());
            assertEquals(1, treeHits.get());

            // Unconfigured environment returns null cleanly
            assertNull(ArgoCdService.fetchStatus("staging", "backend-api-staging", run));

            // End-to-end GET api/runs includes run.argoCd JSON
            JenkinsRule.WebClient wc = j.createWebClient();
            wc.getOptions().setJavaScriptEnabled(false);
            wc.getOptions().setCssEnabled(false);
            Page apiPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
            assertEquals(200, apiPage.getWebResponse().getStatusCode());
            JSONObject root = JSONObject.fromObject(apiPage.getWebResponse().getContentAsString());
            JSONObject runJson = root.getJSONArray("runs").getJSONObject(0);
            assertEquals("Deploy Prod", runJson.getString("argoStageName"));
            assertTrue(runJson.has("argoCd"));
            JSONObject argoJson = runJson.getJSONObject("argoCd");
            assertEquals("prod", argoJson.getString("clusterName"));
            assertEquals("Synced", argoJson.getString("syncStatus"));
            assertEquals("Degraded", argoJson.getString("healthStatus"));
            assertTrue(argoJson.toString().contains("CrashLoopBackOff"));
            assertTrue(appHits.get() >= 1);
        } finally {
            ArgoCdService.clearCache();
            server.stop(0);
        }
    }

    private static void respondJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
