package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.domains.Domain;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import hudson.model.User;
import hudson.security.ACL;
import hudson.util.FormValidation;
import hudson.util.Secret;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.springframework.security.access.AccessDeniedException;
import io.jenkins.plugins.fleetstages.config.ArgoClusterConfig;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.model.ArgoResourceNodeDto;
import io.jenkins.plugins.fleetstages.model.ArgoStatusDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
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
            assertEquals("Synced", pod.getSyncStatus());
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

    @Test
    public void expandsAppOfAppsAndCommaSeparatedApps() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // App of Apps (depth 1): fp-root -> child Application qa-at-api -> Deployment + Pod
        server.createContext("/api/v1/applications/fp-root/resource-tree", exchange -> respondJson(exchange, 200,
                "{\"nodes\":["
                        + "{\"uid\":\"root-app-uid\",\"kind\":\"Application\",\"name\":\"fp-root\","
                        + "\"health\":{\"status\":\"Healthy\"},\"parentRefs\":[]},"
                        + "{\"uid\":\"child-app-uid\",\"kind\":\"Application\",\"name\":\"qa-at-api\","
                        + "\"health\":{\"status\":\"Degraded\"},\"parentRefs\":[{\"uid\":\"root-app-uid\"}]}"
                        + "]}"));
        server.createContext("/api/v1/applications/fp-root", exchange -> respondJson(exchange, 200,
                "{\"status\":{\"sync\":{\"status\":\"Synced\",\"revision\":\"rev-root\"},"
                        + "\"health\":{\"status\":\"Degraded\"}}}"));
        server.createContext("/api/v1/applications/qa-at-api/resource-tree", exchange -> respondJson(exchange, 200,
                "{\"nodes\":["
                        + "{\"uid\":\"dep-qa\",\"group\":\"apps\",\"kind\":\"Deployment\",\"namespace\":\"qa-ns\",\"name\":\"qa-at-api\","
                        + "\"health\":{\"status\":\"Degraded\",\"message\":\"ProgressDeadlineExceeded\"},\"parentRefs\":[]},"
                        + "{\"uid\":\"pod-qa\",\"group\":\"\",\"kind\":\"Pod\",\"namespace\":\"qa-ns\",\"name\":\"qa-at-api-pod\","
                        + "\"health\":{\"status\":\"Degraded\",\"message\":\"CrashLoopBackOff\"},"
                        + "\"parentRefs\":[{\"uid\":\"dep-qa\"}]}"
                        + "]}"));

        // Comma-separated root apps: app-a, app-b
        server.createContext("/api/v1/applications/app-a/resource-tree", exchange -> respondJson(exchange, 200,
                "{\"nodes\":[{\"uid\":\"dep-a\",\"kind\":\"Deployment\",\"name\":\"dep-a\","
                        + "\"health\":{\"status\":\"Healthy\"},\"parentRefs\":[]}]}"));
        server.createContext("/api/v1/applications/app-a", exchange -> respondJson(exchange, 200,
                "{\"status\":{\"sync\":{\"status\":\"Synced\",\"revision\":\"rev-a\"},"
                        + "\"health\":{\"status\":\"Healthy\"}}}"));
        server.createContext("/api/v1/applications/app-b/resource-tree", exchange -> respondJson(exchange, 200,
                "{\"nodes\":[{\"uid\":\"dep-b\",\"kind\":\"Deployment\",\"name\":\"dep-b\","
                        + "\"health\":{\"status\":\"Degraded\"},\"parentRefs\":[]}]}"));
        server.createContext("/api/v1/applications/app-b", exchange -> respondJson(exchange, 200,
                "{\"status\":{\"sync\":{\"status\":\"OutOfSync\",\"revision\":\"rev-b\"},"
                        + "\"health\":{\"status\":\"Degraded\"}}}"));
        server.start();

        try {
            String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            assertNotNull(cfg);
            cfg.setArgoClusters(List.of(new ArgoClusterConfig("prod", serverUrl, "", false)));
            ArgoCdService.clearCache();

            // 1. Verify App of Apps depth-1 expansion and parentUid linking
            ArgoStatusDto appOfApps = ArgoCdService.fetchStatus("prod", "fp-root", null);
            assertNotNull(appOfApps);
            assertNull(appOfApps.getError());
            assertEquals("fp-root", appOfApps.getAppName());
            assertEquals("Synced", appOfApps.getSyncStatus());
            assertEquals("Degraded", appOfApps.getHealthStatus());

            List<ArgoResourceNodeDto> aooNodes = appOfApps.getResources();
            assertEquals(4, aooNodes.size());
            ArgoResourceNodeDto childApp = findByUid(aooNodes, "child-app-uid");
            assertEquals("qa-at-api", childApp.getName());
            assertEquals(List.of("root-app-uid"), childApp.getParentUids());

            ArgoResourceNodeDto depQa = findByUid(aooNodes, "dep-qa");
            assertEquals(List.of("child-app-uid"), depQa.getParentUids());
            assertEquals("apps", depQa.getGroup());
            assertEquals("qa-ns", depQa.getNamespace());
            assertEquals("qa-at-api", depQa.getAppName());
            ArgoResourceNodeDto podQa = findByUid(aooNodes, "pod-qa");
            assertEquals(List.of("dep-qa"), podQa.getParentUids());
            assertEquals("", podQa.getGroup());
            assertEquals("qa-ns", podQa.getNamespace());
            assertEquals("qa-at-api", podQa.getAppName());
            assertEquals("CrashLoopBackOff", podQa.getMessage());

            // 2. Verify comma-separated FLEET_ARGOCD_APP merges trees and combines worst statuses
            ArgoStatusDto multi = ArgoCdService.fetchStatus("prod", " app-a , app-b ", null);
            assertNotNull(multi);
            assertNull(multi.getError());
            assertEquals("app-a,app-b", multi.getAppName());
            assertEquals("OutOfSync", multi.getSyncStatus());
            assertEquals("Degraded", multi.getHealthStatus());

            List<ArgoResourceNodeDto> multiNodes = multi.getResources();
            assertEquals(4, multiNodes.size());
            assertEquals(List.of("app:app-a"), findByUid(multiNodes, "dep-a").getParentUids());
            assertEquals(List.of("app:app-b"), findByUid(multiNodes, "dep-b").getParentUids());
        } finally {
            ArgoCdService.clearCache();
            server.stop(0);
        }
    }

    @Test
    public void filtersChildAppsOverlaysSyncStatusAndEnforcesResourceLimit() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/applications/stand-root/resource-tree", exchange -> respondJson(exchange, 200,
                "{\"nodes\":["
                        + "{\"uid\":\"root-uid\",\"kind\":\"Application\",\"name\":\"stand-root\","
                        + "\"health\":{\"status\":\"Degraded\"},\"parentRefs\":[]},"
                        + "{\"uid\":\"api-uid\",\"kind\":\"Application\",\"name\":\"api-dev\","
                        + "\"health\":{\"status\":\"Healthy\"},\"parentRefs\":[{\"uid\":\"root-uid\"}]},"
                        + "{\"uid\":\"bill-uid\",\"kind\":\"Application\",\"name\":\"billing-dev\","
                        + "\"health\":{\"status\":\"Degraded\"},\"parentRefs\":[{\"uid\":\"root-uid\"}]}"
                        + "]}"));
        server.createContext("/api/v1/applications/stand-root", exchange -> respondJson(exchange, 200,
                "{\"status\":{\"sync\":{\"status\":\"OutOfSync\",\"revision\":\"rev-root\"},"
                        + "\"health\":{\"status\":\"Degraded\"},"
                        + "\"resources\":["
                        + "{\"group\":\"argoproj.io\",\"kind\":\"Application\",\"namespace\":\"argocd\",\"name\":\"api-dev\",\"status\":\"Synced\"},"
                        + "{\"group\":\"argoproj.io\",\"kind\":\"Application\",\"namespace\":\"argocd\",\"name\":\"billing-dev\",\"status\":\"OutOfSync\"}"
                        + "]}}"));
        server.createContext("/api/v1/applications/api-dev/resource-tree", exchange -> respondJson(exchange, 200,
                "{\"nodes\":["
                        + "{\"uid\":\"cm-1\",\"group\":\"\",\"kind\":\"ConfigMap\",\"namespace\":\"dev\",\"name\":\"api-config\",\"parentRefs\":[]},"
                        + "{\"uid\":\"dep-1\",\"group\":\"apps\",\"kind\":\"Deployment\",\"namespace\":\"dev\",\"name\":\"api-dev\","
                        + "\"health\":{\"status\":\"Healthy\"},\"parentRefs\":[]}"
                        + "]}"));
        server.createContext("/api/v1/applications/api-dev", exchange -> respondJson(exchange, 200,
                "{\"status\":{\"sync\":{\"status\":\"Synced\",\"revision\":\"rev-api\"},"
                        + "\"health\":{\"status\":\"Healthy\"},"
                        + "\"resources\":["
                        + "{\"group\":\"\",\"kind\":\"ConfigMap\",\"namespace\":\"dev\",\"name\":\"api-config\",\"status\":\"Synced\"},"
                        + "{\"group\":\"apps\",\"kind\":\"Deployment\",\"namespace\":\"dev\",\"name\":\"api-dev\",\"status\":\"Synced\"}"
                        + "]}}"));
        server.start();

        try {
            String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            assertNotNull(cfg);
            cfg.setArgoClusters(List.of(new ArgoClusterConfig("prod", serverUrl, "", false)));
            cfg.setHideArgoChildResourcesOverLimit(true);
            cfg.setMaxArgoChildResources(50);
            ArgoCdService.clearCache();

            // 1. FLEET_ARGOCD_CHILD_APPS filters out billing-dev, ignores missing-app, overlays Synced on ConfigMap,
            //    and computes summary status from selected child app (Synced / Healthy) rather than Degraded root.
            ArgoStatusDto filtered = ArgoCdService.fetchStatus("prod", "stand-root", "api-dev, missing-app", null);
            assertNotNull(filtered);
            assertEquals("Synced", filtered.getSyncStatus());
            assertEquals("Healthy", filtered.getHealthStatus());
            assertEquals("rev-api", filtered.getRevision());
            assertFalse(filtered.isResourcesHidden());

            List<ArgoResourceNodeDto> nodes = filtered.getResources();
            assertEquals(4, nodes.size());
            assertTrue(nodes.stream().noneMatch(n -> "billing-dev".equals(n.getName())));
            ArgoResourceNodeDto cm = findByUid(nodes, "cm-1");
            assertEquals("Synced", cm.getSyncStatus());
            assertNull(cm.getHealthStatus());
            ArgoResourceNodeDto dep = findByUid(nodes, "dep-1");
            assertEquals("Synced", dep.getSyncStatus());
            assertEquals("Healthy", dep.getHealthStatus());

            // 2. When child K8s resources exceed maxArgoChildResources, hide them and keep only Application cards.
            cfg.setMaxArgoChildResources(1);
            ArgoStatusDto limited = ArgoCdService.fetchStatus("prod", "stand-root", "api-dev", null);
            assertNotNull(limited);
            assertTrue(limited.isResourcesHidden());
            assertEquals(2, limited.getHiddenResourceCount());
            assertEquals(1, limited.getResourceLimit());
            assertEquals(2, limited.getResources().size());
            assertTrue(limited.getResources().stream().allMatch(n -> "Application".equals(n.getKind())));

            JSONObject json = limited.toJson();
            assertTrue(json.getBoolean("resourcesHidden"));
            assertEquals(2, json.getInt("hiddenResourceCount"));
            assertEquals(1, json.getInt("resourceLimit"));

            // 3. End-to-end WorkflowJob pipeline with env.FLEET_ARGOCD_CHILD_APPS via GET api/runs
            cfg.setMaxArgoChildResources(50);
            ArgoCdService.clearCache();
            Folder ac = j.createProject(Folder.class, "AC-CHILD");
            WorkflowJob childJob = ac.createProject(WorkflowJob.class, "child-filter-job");
            childJob.setDefinition(new CpsFlowDefinition(
                    "env.FLEET_ARGOCD_CLUSTER = 'prod'\n"
                            + "env.FLEET_ARGOCD_APP = 'stand-root'\n"
                            + "env.FLEET_ARGOCD_CHILD_APPS = 'api-dev'\n"
                            + "stage('Build') { echo 'ok' }\n"
                            + "stage('Argo Deploy') { echo 'deployed' }\n",
                    true));
            WorkflowRun childRun = j.assertBuildStatusSuccess(childJob.scheduleBuild2(0));
            RunGraphDto extracted = StageTreeExtractor.extractRunGraph(childRun, "AC-CHILD");
            assertEquals("api-dev", extracted.getArgoChildApps());

            JenkinsRule.WebClient wc = j.createWebClient();
            wc.getOptions().setJavaScriptEnabled(false);
            wc.getOptions().setCssEnabled(false);
            Page apiPage = wc.getPage(new URL(j.getURL(), "job/AC-CHILD/fleet-stages/api/runs"));
            assertEquals(200, apiPage.getWebResponse().getStatusCode());
            JSONObject apiRoot = JSONObject.fromObject(apiPage.getWebResponse().getContentAsString());
            JSONObject argoJson = apiRoot.getJSONArray("runs").getJSONObject(0).getJSONObject("argoCd");
            assertEquals("Synced", argoJson.getString("syncStatus"));
            assertEquals("Healthy", argoJson.getString("healthStatus"));
            String argoStr = argoJson.toString();
            assertTrue(argoStr.contains("api-config"));
            assertTrue(argoStr.contains("\"syncStatus\":\"Synced\""));
            assertFalse(argoStr.contains("billing-dev"));
        } finally {
            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            if (cfg != null) {
                cfg.setMaxArgoChildResources(50);
                cfg.setHideArgoChildResourcesOverLimit(true);
            }
            ArgoCdService.clearCache();
            server.stop(0);
        }
    }

    @Test
    public void enrichesArgoWhenAnchorStageIsRunningOrTerminalAndDefersBeforeStart() {
        StageNodeDto buildOk = new StageNodeDto("1", "Build", "SUCCESS", 100L, "build", null, null, null, 0);
        StageNodeDto argoRunning = new StageNodeDto("2", "Argo Deploy", "RUNNING", 50L, "argo", null, null, null, 0);
        StageNodeDto argoFailed = new StageNodeDto("2", "Argo Deploy", "FAILED", 50L, "argo", null, null, null, 0);
        StageNodeDto argoSuccess = new StageNodeDto("2", "Argo Deploy", "SUCCESS", 50L, "argo", null, null, null, 0);

        RunGraphDto runningArgo = new RunGraphDto();
        runningArgo.setBuilding(true);
        runningArgo.setStages(List.of(buildOk, argoRunning));
        assertTrue(ArgoCdService.shouldEnrichRun(null, runningArgo));

        for (String pendingStatus : List.of("NOT_EXECUTED", "QUEUED", "PENDING", "NOT_BUILT")) {
            StageNodeDto argoPending = new StageNodeDto("2", "Argo Deploy", pendingStatus, 0L, "argo", null, null, null, 0);
            RunGraphDto pendingRun = new RunGraphDto();
            pendingRun.setBuilding(true);
            pendingRun.setStages(List.of(buildOk, argoPending));
            assertFalse("Expected deferral for status " + pendingStatus,
                    ArgoCdService.shouldEnrichRun(null, pendingRun));
        }

        RunGraphDto failedArgo = new RunGraphDto();
        failedArgo.setBuilding(true);
        failedArgo.setStages(List.of(buildOk, argoFailed));
        assertTrue(ArgoCdService.shouldEnrichRun(null, failedArgo));

        RunGraphDto finishedArgo = new RunGraphDto();
        finishedArgo.setBuilding(true);
        finishedArgo.setStages(List.of(buildOk, argoSuccess));
        assertTrue(ArgoCdService.shouldEnrichRun(null, finishedArgo));

        // Explicit FLEET_ARGOCD_STAGE not reached yet while run is building -> defer
        RunGraphDto waitingExplicit = new RunGraphDto();
        waitingExplicit.setBuilding(true);
        waitingExplicit.setArgoStageName("Deploy Prod");
        waitingExplicit.setStages(List.of(buildOk));
        assertFalse(ArgoCdService.shouldEnrichRun(null, waitingExplicit));

        // Explicit FLEET_ARGOCD_STAGE is RUNNING -> enrich live
        RunGraphDto runningExplicit = new RunGraphDto();
        runningExplicit.setBuilding(true);
        runningExplicit.setArgoStageName("Deploy Prod");
        runningExplicit.setStages(List.of(
                buildOk,
                new StageNodeDto("2", "Deploy Prod", "RUNNING", 20L, "deploy", null, null, null, 0)));
        assertTrue(ArgoCdService.shouldEnrichRun(null, runningExplicit));

        // No Argo stage at all -> defer while building, enrich once run finishes
        RunGraphDto noArgoBuilding = new RunGraphDto();
        noArgoBuilding.setBuilding(true);
        noArgoBuilding.setStages(List.of(buildOk));
        assertFalse(ArgoCdService.shouldEnrichRun(null, noArgoBuilding));

        RunGraphDto noArgoFinished = new RunGraphDto();
        noArgoFinished.setBuilding(false);
        noArgoFinished.setStages(List.of(buildOk));
        assertTrue(ArgoCdService.shouldEnrichRun(null, noArgoFinished));
    }

    @Test
    public void enrichRunFetchesLiveStatusDuringRunningDeployStage() throws Exception {
        AtomicInteger appHits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/applications/live-app/resource-tree", exchange ->
                respondJson(exchange, 200, "{\"nodes\":[{\"uid\":\"pod-1\",\"kind\":\"Pod\",\"name\":\"live-app-pod\","
                        + "\"health\":{\"status\":\"Progressing\",\"message\":\"ContainerCreating\"},\"parentRefs\":[]}]}"));
        server.createContext("/api/v1/applications/live-app", exchange -> {
            appHits.incrementAndGet();
            respondJson(exchange, 200,
                    "{\"status\":{\"sync\":{\"status\":\"OutOfSync\",\"revision\":\"rev123\"},\"health\":{\"status\":\"Progressing\"}}}");
        });
        server.start();

        try {
            String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            assertNotNull(cfg);
            cfg.setArgoClusters(List.of(new ArgoClusterConfig("prod", serverUrl, null, false)));
            ArgoCdService.clearCache();

            RunGraphDto dto = new RunGraphDto();
            dto.setBuilding(true);
            dto.setArgoClusterName("prod");
            dto.setArgoAppName("live-app");
            dto.setArgoStageName("Deploy Prod");
            dto.setStages(List.of(
                    new StageNodeDto("1", "Build", "SUCCESS", 100L, "build", null, null, null, 0),
                    new StageNodeDto("2", "Deploy Prod", "RUNNING", 25L, "deploy", null, null, null, 0)));

            ArgoCdService.enrichRun(null, dto);
            assertNotNull(dto.getArgoCd());
            assertEquals("OutOfSync", dto.getArgoCd().getSyncStatus());
            assertEquals("Progressing", dto.getArgoCd().getHealthStatus());
            ArgoResourceNodeDto pod = dto.getArgoCd().getResources().stream()
                    .filter(r -> "Pod".equals(r.getKind()))
                    .findFirst()
                    .orElseThrow();
            assertEquals("ContainerCreating", pod.getMessage());
            assertEquals(1, appHits.get());
        } finally {
            ArgoCdService.clearCache();
            server.stop(0);
        }
    }

    @Test
    public void testConnectionValidatesUrlCredentialsAuthAndAdminPermission() throws Exception {
        AtomicInteger statusToReturn = new AtomicInteger(200);
        AtomicReference<String> bodyToReturn = new AtomicReference<>("{\"loggedIn\":true,\"username\":\"ci-bot\"}");
        AtomicReference<String> seenAuth = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/session/userinfo", exchange -> {
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respondJson(exchange, statusToReturn.get(), bodyToReturn.get());
        });
        server.start();

        try {
            String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            StringCredentialsImpl creds = new StringCredentialsImpl(
                    CredentialsScope.GLOBAL,
                    "argo-test-conn-token",
                    "Argo Test Token",
                    Secret.fromString("secret-conn-token"));
            CredentialsProvider.lookupStores(j.jenkins).iterator().next()
                    .addCredentials(Domain.global(), creds);

            ArgoClusterConfig.DescriptorImpl descriptor =
                    j.jenkins.getDescriptorByType(ArgoClusterConfig.DescriptorImpl.class);
            assertNotNull(descriptor);

            // Empty and invalid URLs
            assertEquals(FormValidation.Kind.ERROR,
                    descriptor.doTestConnection("", "argo-test-conn-token", false, "").kind);
            assertEquals(FormValidation.Kind.ERROR,
                    descriptor.doTestConnection("ftp://argo.local", "argo-test-conn-token", false, "").kind);

            // Missing credential ID
            assertEquals(FormValidation.Kind.ERROR,
                    descriptor.doTestConnection(serverUrl, "nonexistent-cred", false, "").kind);

            // Successful authenticated check
            FormValidation ok = descriptor.doTestConnection(serverUrl + "/", "argo-test-conn-token", false, "");
            assertEquals(FormValidation.Kind.OK, ok.kind);
            assertTrue(ok.getMessage().contains("ci-bot"));
            assertEquals("Bearer secret-conn-token", seenAuth.get());

            // Unauthenticated session warning
            bodyToReturn.set("{\"loggedIn\":false}");
            FormValidation warn = descriptor.doTestConnection(serverUrl, "argo-test-conn-token", false, "");
            assertEquals(FormValidation.Kind.WARNING, warn.kind);

            // HTTP 401 error
            statusToReturn.set(401);
            bodyToReturn.set("{\"error\":\"unauthorized\"}");
            FormValidation authErr = descriptor.doTestConnection(serverUrl, "argo-test-conn-token", false, "");
            assertEquals(FormValidation.Kind.ERROR, authErr.kind);
            assertTrue(authErr.getMessage().contains("401"));

            // Non-admin user must be denied
            j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
            MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
            auth.grant(jenkins.model.Jenkins.READ).everywhere().to("reader");
            j.jenkins.setAuthorizationStrategy(auth);

            User reader = User.getById("reader", true);
            boolean denied = false;
            try (var ignored = ACL.as2(reader.impersonate2())) {
                descriptor.doTestConnection(serverUrl, "argo-test-conn-token", false, "");
            } catch (AccessDeniedException expected) {
                denied = true;
            }
            assertTrue("Non-admin user must be denied doTestConnection", denied);
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void ssrfAndPemValidationChecks() {
        assertNull(ArgoHttpSupport.validateServerUrl("http://argocd"));
        assertNull(ArgoHttpSupport.validateServerUrl("https://argocd.corp.local:8443/"));
        assertNotNull(ArgoHttpSupport.validateServerUrl("http://169.254.169.254"));
        assertNotNull(ArgoHttpSupport.validateServerUrl("http://metadata.google.internal"));
        assertNotNull(ArgoHttpSupport.validateServerUrl("https://user:pass@argocd.local"));
        assertNotNull(ArgoHttpSupport.validateServerUrl("https://argocd.local?foo=bar"));
        assertNull(ArgoHttpSupport.validateCaCertificatePem(""));
        assertNotNull(ArgoHttpSupport.validateCaCertificatePem("not-a-valid-pem-cert"));
    }

    private static ArgoResourceNodeDto findByUid(List<ArgoResourceNodeDto> nodes, String uid) {
        return nodes.stream().filter(n -> uid.equals(n.getUid())).findFirst().orElseThrow();
    }

    private static void respondJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
