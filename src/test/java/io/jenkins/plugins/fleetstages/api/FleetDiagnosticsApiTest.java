package io.jenkins.plugins.fleetstages.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Item;
import io.jenkins.plugins.fleetstages.config.ArgoClusterConfig;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.service.ArgoCdService;
import java.net.URL;
import java.util.List;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.htmlunit.HttpMethod;
import org.htmlunit.Page;
import org.htmlunit.WebRequest;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for {@code GET api/diagnostics} (#A65): {@link Jenkins#ADMINISTER} RBAC,
 * JSON metrics payload, Prometheus exposition format, and System configuration summary.
 */
public class FleetDiagnosticsApiTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Before
    public void resetStats() {
        GraphCache.get().clear();
        GraphCache.get().resetStats();
        ArgoCdService.clearCache();
        FleetDiagnosticsSupport.resetMetricsForTest();
    }

    @Test
    public void diagnosticsRequiresAdminAndExposesJsonAndPrometheusMetrics() throws Exception {
        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.ADMINISTER).everywhere().to("admin");
        auth.grant(Jenkins.READ, Item.READ).everywhere().to("viewer");
        j.jenkins.setAuthorizationStrategy(auth);

        Folder folder = j.createProject(Folder.class, "AC-Diag");
        Folder fp = folder.createProject(Folder.class, "FP1");
        WorkflowJob job = fp.createProject(WorkflowJob.class, "orders-api");
        job.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'ok' }", true));
        j.assertBuildStatusSuccess(job.scheduleBuild2(0));

        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        cfg.setArgoClusters(List.of(new ArgoClusterConfig("prod", "https://argocd.example.internal", "", false)));
        ArgoCdService.openCircuitForTest("https://argocd.example.internal", 300_000L);

        // Non-admin viewer can read api/runs, which records GraphCache miss/hit & doRuns latency
        try (JenkinsRule.WebClient viewerClient = j.createWebClient()) {
            viewerClient.getOptions().setJavaScriptEnabled(false);
            viewerClient.getOptions().setCssEnabled(false);
            viewerClient.getOptions().setThrowExceptionOnFailingStatusCode(false);
            viewerClient.login("viewer");

            Page runs1 = viewerClient.getPage(new URL(j.getURL(), "job/AC-Diag/fleet-stages/api/runs"));
            assertEquals(200, runs1.getWebResponse().getStatusCode());
            JSONObject runsJson = JSONObject.fromObject(runs1.getWebResponse().getContentAsString());
            long rev = runsJson.getLong("rev");

            Page runs2 = viewerClient.getPage(new URL(j.getURL(), "job/AC-Diag/fleet-stages/api/runs"));
            assertEquals(200, runs2.getWebResponse().getStatusCode());

            Page runs304 = viewerClient.getPage(new URL(j.getURL(), "job/AC-Diag/fleet-stages/api/runs?sinceRev=" + rev));
            assertEquals(304, runs304.getWebResponse().getStatusCode());

            Page denied = viewerClient.getPage(new URL(j.getURL(), "fleet-stages/api/diagnostics"));
            assertEquals(403, denied.getWebResponse().getStatusCode());
        }

        try (JenkinsRule.WebClient adminClient = j.createWebClient()) {
            adminClient.getOptions().setJavaScriptEnabled(false);
            adminClient.getOptions().setCssEnabled(false);
            adminClient.login("admin");

            // 1. Default JSON output
            Page diagPage = adminClient.getPage(new URL(j.getURL(), "fleet-stages/api/diagnostics"));
            assertEquals(200, diagPage.getWebResponse().getStatusCode());
            assertTrue(diagPage.getWebResponse().getContentType().contains("application/json"));

            JSONObject json = JSONObject.fromObject(diagPage.getWebResponse().getContentAsString());
            assertTrue(json.getJSONObject("jvm").getLong("maxHeapBytes") > 0L);
            assertTrue(json.getJSONObject("graphCache").getLong("hits") >= 1L);
            assertTrue(json.getJSONObject("graphCache").getLong("misses") >= 1L);
            assertTrue(json.getJSONObject("runIndex").getInt("totalBufferedRuns") >= 1);
            assertEquals(3L, json.getJSONObject("restApi").getLong("runsRequests"));
            assertEquals(1L, json.getJSONObject("restApi").getLong("runsNotModified304"));
            assertTrue(json.getJSONObject("restApi").getDouble("runsLatencyP95Ms") >= 0.0);
            assertEquals(1, json.getJSONObject("argoCd").getInt("openCircuits"));
            JSONObject cluster0 = json.getJSONObject("argoCd").getJSONArray("clusters").getJSONObject(0);
            assertEquals("prod", cluster0.getString("name"));
            assertTrue(cluster0.getBoolean("circuitOpen"));

            // 2. Prometheus via ?format=prometheus
            Page promQueryPage = adminClient.getPage(new URL(j.getURL(), "fleet-stages/api/diagnostics?format=prometheus"));
            assertEquals(200, promQueryPage.getWebResponse().getStatusCode());
            assertTrue(promQueryPage.getWebResponse().getContentType().contains("text/plain"));
            String promText = promQueryPage.getWebResponse().getContentAsString();
            assertTrue(promText.contains("fleet_stages_graph_cache_hits_total "));
            assertTrue(promText.contains("fleet_stages_api_runs_requests_total 3"));
            assertTrue(promText.contains("fleet_stages_api_runs_not_modified_total 1"));
            assertTrue(promText.contains("fleet_stages_argocd_circuit_open{cluster=\"prod\",url=\"https://argocd.example.internal\"} 1"));

            // 3. Prometheus via Accept: text/plain header
            WebRequest acceptReq = new WebRequest(new URL(j.getURL(), "job/AC-Diag/fleet-stages/api/diagnostics"), HttpMethod.GET);
            acceptReq.setAdditionalHeader("Accept", "text/plain; version=0.0.4");
            Page promAcceptPage = adminClient.getPage(acceptReq);
            assertEquals(200, promAcceptPage.getWebResponse().getStatusCode());
            assertTrue(promAcceptPage.getWebResponse().getContentAsString().contains("fleet_stages_api_runs_latency_ms{quantile=\"0.95\"}"));
        }

        String summary = cfg.getDiagnosticsSummary();
        assertFalse(summary.isBlank());
        assertTrue(summary.contains("GraphCache:"));
        assertTrue(summary.contains("Argo CD circuits open: 1/1"));
    }
}
