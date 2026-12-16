package io.jenkins.plugins.fleetstages.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Item;
import hudson.model.Result;
import hudson.model.User;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import java.net.URL;
import jenkins.model.Jenkins;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.htmlunit.Page;
import org.htmlunit.WebResponse;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * End-to-end HTTP and RBAC integration tests for {@link FleetStagesRestApi}.
 */
public class FleetStagesRestApiTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void restApiReturnsSchemaAndEnforcesFolderAndJobRbac() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fpPayments = ac.createProject(Folder.class, "FP-Payments");
        WorkflowJob paymentsApi = fpPayments.createProject(WorkflowJob.class, "payments-api");
        paymentsApi.setDefinition(new CpsFlowDefinition(
                "stage('Checkout') { echo 'ok' }\n"
                        + "stage('Build') { echo 'built' }\n",
                true));

        Folder fpSecret = ac.createProject(Folder.class, "FP-Secret");
        WorkflowJob secretApi = fpSecret.createProject(WorkflowJob.class, "secret-api");
        secretApi.setDefinition(new CpsFlowDefinition(
                "stage('SecretStage') { echo 'classified' }\n",
                true));

        j.assertBuildStatusSuccess(paymentsApi.scheduleBuild2(0));
        j.assertBuildStatusSuccess(secretApi.scheduleBuild2(0));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice", "bob");
        auth.grant(Item.READ).onItems(ac).to("alice");
        auth.grant(Item.READ).onFolders(fpPayments).to("alice");
        j.jenkins.setAuthorizationStrategy(auth);

        // Sanity check permissions for alice and bob
        try (ACLContext ignored = ACL.as(User.getById("alice", true))) {
            assertTrue(ac.hasPermission(Item.READ));
            assertTrue(fpPayments.hasPermission(Item.READ));
            assertTrue(paymentsApi.hasPermission(Item.READ));
            assertFalse(fpSecret.hasPermission(Item.READ));
            assertFalse(secretApi.hasPermission(Item.READ));
        }
        try (ACLContext ignored = ACL.as(User.getById("bob", true))) {
            assertFalse(ac.hasPermission(Item.READ));
        }

        // Alice queries /job/AC/fleet-stages/api/runs -> HTTP 200 JSON matching TZ §5.1 schema
        JenkinsRule.WebClient aliceWc = j.createWebClient();
        aliceWc.login("alice", "alice");

        Page runsPage = aliceWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        WebResponse aliceRsp = runsPage.getWebResponse();
        assertEquals(200, aliceRsp.getStatusCode());
        assertTrue(aliceRsp.getContentType().contains("application/json"));
        assertEquals("no-store", aliceRsp.getResponseHeaderValue("Cache-Control"));

        JSONObject root = JSONObject.fromObject(aliceRsp.getContentAsString());
        assertTrue(root.has("generatedAt"));
        assertTrue(root.getLong("generatedAt") > 0L);
        assertFalse(root.getBoolean("hasRunning"));

        JSONArray folders = root.getJSONArray("folders");
        assertEquals(1, folders.size());
        assertEquals("FP-Payments", folders.getString(0));
        assertFalse(folders.contains("FP-Secret"));

        JSONArray runs = root.getJSONArray("runs");
        assertEquals(1, runs.size());

        JSONObject runObj = runs.getJSONObject(0);
        assertEquals("FP-Payments/payments-api#1", runObj.getString("uid"));
        assertEquals("FP-Payments", runObj.getString("fp"));
        assertEquals("payments-api", runObj.getString("app"));
        assertEquals("AC/FP-Payments/payments-api", runObj.getString("jobFullName"));
        assertTrue(runObj.getString("jobUrl").contains("job/AC/job/FP-Payments/job/payments-api/"));
        assertEquals(1, runObj.getInt("buildNumber"));
        assertTrue(runObj.getString("buildUrl").contains("job/AC/job/FP-Payments/job/payments-api/1/"));
        assertEquals("SUCCESS", runObj.getString("status"));
        assertFalse(runObj.getBoolean("building"));
        assertTrue(runObj.getLong("startTimeMillis") > 0L);
        assertTrue(runObj.getLong("durationMillis") >= 0L);
        assertTrue(runObj.has("sharedLibVersion"));
        assertEquals(0, runObj.getInt("changesCount"));

        JSONArray stages = runObj.getJSONArray("stages");
        assertEquals(2, stages.size());

        JSONObject firstStage = stages.getJSONObject(0);
        assertTrue(firstStage.has("nodeId"));
        assertEquals("Checkout", firstStage.getString("name"));
        assertEquals("SUCCESS", firstStage.getString("status"));
        assertTrue(firstStage.getLong("durationMillis") >= 0L);
        assertEquals("git", firstStage.getString("iconHint"));
        assertTrue(firstStage.has("errorSummary"));
        assertTrue(firstStage.getJSONArray("downstream").isEmpty());
        assertEquals(0, firstStage.getInt("overflowCount"));

        assertEquals("Build", stages.getJSONObject(1).getString("name"));
        assertEquals("build", stages.getJSONObject(1).getString("iconHint"));

        // Query filters and RootAction (/fleet-stages/api/runs) also enforce RBAC
        Page filteredPage = aliceWc.getPage(
                new URL(j.getURL(), "job/AC/fleet-stages/api/runs?fp=FP-Payments&status=FAILED&limit=5"));
        assertEquals(200, filteredPage.getWebResponse().getStatusCode());
        JSONObject filteredJson = JSONObject.fromObject(filteredPage.getWebResponse().getContentAsString());
        assertEquals(0, filteredJson.getJSONArray("runs").size());

        Page rootApiPage = aliceWc.getPage(new URL(j.getURL(), "fleet-stages/api/runs"));
        assertEquals(200, rootApiPage.getWebResponse().getStatusCode());
        JSONObject rootApiJson = JSONObject.fromObject(rootApiPage.getWebResponse().getContentAsString());
        assertEquals(1, rootApiJson.getJSONArray("runs").size());
        assertEquals("AC/FP-Payments/payments-api",
                rootApiJson.getJSONArray("runs").getJSONObject(0).getString("jobFullName"));

        // Alice can also view the folder UI shell (no 500/Jelly errors)
        JenkinsRule.WebClient uiWc = j.createWebClient();
        uiWc.getOptions().setJavaScriptEnabled(false);
        uiWc.getOptions().setCssEnabled(false);
        uiWc.login("alice", "alice");
        Page uiPage = uiWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/"));
        assertEquals(200, uiPage.getWebResponse().getStatusCode());
        assertTrue(uiPage.getWebResponse().getContentAsString().contains("jfs-root"));

        // Bob (NO READ on AC) gets HTTP 403 or 404 and sees zero secret/payment data
        JenkinsRule.WebClient bobWc = j.createWebClient();
        bobWc.getOptions().setJavaScriptEnabled(false);
        bobWc.getOptions().setCssEnabled(false);
        bobWc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        bobWc.login("bob", "bob");

        Page bobPage = bobWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        int bobStatus = bobPage.getWebResponse().getStatusCode();
        assertTrue("Expected HTTP 403 or 404 for unauthorized bob, got " + bobStatus,
                bobStatus == 403 || bobStatus == 404);
        String bobBody = bobPage.getWebResponse().getContentAsString();
        assertFalse(bobBody.contains("payments-api"));
        assertFalse(bobBody.contains("secret-api"));
    }

    @Test
    public void defaultLimitIsFiveAndRespectsQueryLimit() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Limit");
        WorkflowJob job = ac.createProject(WorkflowJob.class, "limit-app");
        job.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'ok' }", true));
        for (int i = 0; i < 7; i++) {
            j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        }

        JenkinsRule.WebClient wc = j.createWebClient();
        Page defaultPage = wc.getPage(new URL(j.getURL(), "job/AC-Limit/fleet-stages/api/runs"));
        JSONObject defaultJson = JSONObject.fromObject(defaultPage.getWebResponse().getContentAsString());
        assertEquals(5, defaultJson.getJSONArray("runs").size());

        Page customPage = wc.getPage(new URL(j.getURL(), "job/AC-Limit/fleet-stages/api/runs?limit=7"));
        JSONObject customJson = JSONObject.fromObject(customPage.getWebResponse().getContentAsString());
        assertEquals(7, customJson.getJSONArray("runs").size());

        Page uiPage = wc.getPage(new URL(j.getURL(), "job/AC-Limit/fleet-stages/"));
        assertTrue(uiPage.getWebResponse().getContentAsString().contains("data-limit=\"5\""));
    }

    @Test
    public void failureClusteringCanBeDisabledInGlobalConfig() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Clusters");
        WorkflowJob appA = ac.createProject(WorkflowJob.class, "app-a");
        WorkflowJob appB = ac.createProject(WorkflowJob.class, "app-b");
        String failingScript = "stage('Deploy') { error('Registry connection timeout') }";
        appA.setDefinition(new CpsFlowDefinition(failingScript, true));
        appB.setDefinition(new CpsFlowDefinition(failingScript, true));

        j.assertBuildStatus(Result.FAILURE, appA.scheduleBuild2(0));
        j.assertBuildStatus(Result.FAILURE, appB.scheduleBuild2(0));

        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        assertTrue(cfg.isEnableFailureClustering());

        JenkinsRule.WebClient wc = j.createWebClient();
        Page enabledPage = wc.getPage(new URL(j.getURL(), "job/AC-Clusters/fleet-stages/api/runs"));
        JSONObject enabledJson = JSONObject.fromObject(enabledPage.getWebResponse().getContentAsString());
        assertEquals(1, enabledJson.getJSONArray("clusters").size());

        cfg.setEnableFailureClustering(false);
        try {
            Page disabledPage = wc.getPage(new URL(j.getURL(), "job/AC-Clusters/fleet-stages/api/runs"));
            JSONObject disabledJson = JSONObject.fromObject(disabledPage.getWebResponse().getContentAsString());
            assertEquals(0, disabledJson.getJSONArray("clusters").size());
        } finally {
            cfg.setEnableFailureClustering(true);
        }
    }

    @Test
    public void cursorAndOffsetPaginationReturnOlderRunsWithoutOverlap() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Page");
        WorkflowJob job = ac.createProject(WorkflowJob.class, "paged-app");
        job.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'ok' }", true));
        for (int i = 0; i < 4; i++) {
            j.assertBuildStatusSuccess(job.scheduleBuild2(0));
            Thread.sleep(20);
        }

        JenkinsRule.WebClient wc = j.createWebClient();
        Page page1 = wc.getPage(new URL(j.getURL(), "job/AC-Page/fleet-stages/api/runs?limit=2"));
        assertEquals(200, page1.getWebResponse().getStatusCode());
        JSONObject p1Json = JSONObject.fromObject(page1.getWebResponse().getContentAsString());
        assertTrue(p1Json.getBoolean("hasMore"));
        long cursor = p1Json.getLong("nextBeforeStartTime");
        assertTrue(cursor > 0L);
        JSONArray p1Runs = p1Json.getJSONArray("runs");
        assertEquals(2, p1Runs.size());
        assertEquals(4, p1Runs.getJSONObject(0).getInt("buildNumber"));
        assertEquals(3, p1Runs.getJSONObject(1).getInt("buildNumber"));

        Page page2Cursor = wc.getPage(
                new URL(j.getURL(), "job/AC-Page/fleet-stages/api/runs?limit=2&beforeStartTime=" + cursor));
        assertEquals(200, page2Cursor.getWebResponse().getStatusCode());
        JSONObject p2Json = JSONObject.fromObject(page2Cursor.getWebResponse().getContentAsString());
        assertFalse(p2Json.getBoolean("hasMore"));
        JSONArray p2Runs = p2Json.getJSONArray("runs");
        assertEquals(2, p2Runs.size());
        assertEquals(2, p2Runs.getJSONObject(0).getInt("buildNumber"));
        assertEquals(1, p2Runs.getJSONObject(1).getInt("buildNumber"));

        Page page2Offset = wc.getPage(new URL(j.getURL(), "job/AC-Page/fleet-stages/api/runs?limit=2&offset=2"));
        assertEquals(200, page2Offset.getWebResponse().getStatusCode());
        JSONObject offJson = JSONObject.fromObject(page2Offset.getWebResponse().getContentAsString());
        assertFalse(offJson.getBoolean("hasMore"));
        JSONArray offRuns = offJson.getJSONArray("runs");
        assertEquals(2, offRuns.size());
        assertEquals(2, offRuns.getJSONObject(0).getInt("buildNumber"));
        assertEquals(1, offRuns.getJSONObject(1).getInt("buildNumber"));
    }
}
