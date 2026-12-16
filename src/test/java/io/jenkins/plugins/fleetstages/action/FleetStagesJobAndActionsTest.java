package io.jenkins.plugins.fleetstages.action;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.BooleanParameterDefinition;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.ChoiceParameterDefinition;
import hudson.model.Item;
import hudson.model.ParametersAction;
import hudson.model.ParametersDefinitionProperty;
import hudson.model.PasswordParameterDefinition;
import hudson.model.Queue;
import hudson.model.Result;
import hudson.model.StringParameterDefinition;
import hudson.model.User;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import java.net.URL;
import jenkins.model.Jenkins;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.htmlunit.HttpMethod;
import org.htmlunit.Page;
import org.htmlunit.WebRequest;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for FR-13, FR-15, FR-16, FR-19, and FR-20:
 * {@link FleetStagesJobAction}, node/cause extraction, queued items, and {@code abort}/{@code rebuild} RBAC.
 */
public class FleetStagesJobAndActionsTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 360;
    }

    @Test
    public void jobActionVisibilityAndMetadataAndQueuedAndAbortRebuildRbac() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");

        WorkflowJob paymentsJob = fp1.createProject(WorkflowJob.class, "payments-api");
        paymentsJob.setDefinition(new CpsFlowDefinition(
                "stage('Build') {\n"
                        + "  node {\n"
                        + "    echo 'built on controller'\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowJob slowJob = fp1.createProject(WorkflowJob.class, "slow-app");
        slowJob.setDefinition(new CpsFlowDefinition(
                "stage('Wait') { sleep time: 300, unit: 'SECONDS' }", true));

        WorkflowJob queuedJob = fp1.createProject(WorkflowJob.class, "queued-app");
        queuedJob.setDefinition(new CpsFlowDefinition("stage('Fast') { echo 'ok' }", true));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("reader", "operator");
        auth.grant(Item.READ).onFolders(ac).to("reader", "operator");
        auth.grant(Item.BUILD, Item.CANCEL).onFolders(ac).to("operator");
        j.jenkins.setAuthorizationStrategy(auth);

        // Run paymentsJob as operator so UserIdCause is recorded
        WorkflowRun paymentsRun;
        try (ACLContext ignored = ACL.as(User.getById("operator", true))) {
            paymentsRun = j.assertBuildStatusSuccess(
                    paymentsJob.scheduleBuild2(0, new CauseAction(new Cause.UserIdCause())));
        }
        assertNotNull(paymentsRun);

        // FR-15: FleetStagesJobAction visibility toggles with enableJobPageView and Item.READ
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        assertNotNull(cfg);
        assertTrue(cfg.isEnableJobPageView());

        try (ACLContext ignored = ACL.as(User.getById("reader", true))) {
            FleetStagesJobAction action = paymentsJob.getAction(FleetStagesJobAction.class);
            assertNotNull(action);
            assertEquals(FleetStagesRootAction.ICON_NAME, action.getIconFileName());
            assertEquals("fleet-stages", action.getUrlName());

            cfg.setEnableJobPageView(false);
            assertNull(action.getIconFileName());
            cfg.setEnableJobPageView(true);
            assertEquals(FleetStagesRootAction.ICON_NAME, action.getIconFileName());
        }

        User stranger = User.getById("stranger", true);
        try (ACLContext ignored = ACL.as(stranger)) {
            FleetStagesJobAction strangerAction = paymentsJob.getAction(FleetStagesJobAction.class);
            if (strangerAction != null) {
                assertNull(strangerAction.getIconFileName());
            }
            assertNull(new FleetStagesJobAction(paymentsJob).getIconFileName());
        }

        // FR-13, FR-15, FR-19: verify job-scoped UI + api/runs returns built-in node + cause
        JenkinsRule.WebClient readerWc = newClient();
        readerWc.login("reader", "reader");

        Page jobUi = readerWc.getPage(new URL(j.getURL(), "job/AC/job/FP-1/job/payments-api/fleet-stages/"));
        assertEquals(200, jobUi.getWebResponse().getStatusCode());
        assertTrue(jobUi.getWebResponse().getContentAsString().contains("jfs-root"));

        Page jobApi = readerWc.getPage(new URL(j.getURL(), "job/AC/job/FP-1/job/payments-api/fleet-stages/api/runs"));
        assertEquals(200, jobApi.getWebResponse().getStatusCode());
        JSONObject jobApiJson = JSONObject.fromObject(jobApi.getWebResponse().getContentAsString());
        assertTrue(jobApiJson.getJSONArray("folders").isEmpty());
        JSONArray jobRuns = jobApiJson.getJSONArray("runs");
        assertEquals(1, jobRuns.size());

        JSONObject payJson = jobRuns.getJSONObject(0);
        assertEquals("built-in", payJson.getString("nodeName"));
        assertTrue(payJson.getString("causeSummary").contains("operator"));
        assertFalse(payJson.getBoolean("canRebuild"));
        assertFalse(payJson.getBoolean("canAbort"));
        assertEquals("built-in", payJson.getJSONArray("stages").getJSONObject(0).getString("nodeName"));

        // Start running and quiet-period queued jobs AFTER first-time Jelly compilation
        WorkflowRun slowRun = slowJob.scheduleBuild2(0).waitForStart();
        j.waitForMessage("Sleeping", slowRun);
        assertNotNull(queuedJob.scheduleBuild2(300));

        // FR-16: Folder api/runs shows QUEUED first, then RUNNING, then completed
        Page acApi = readerWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        assertEquals(200, acApi.getWebResponse().getStatusCode());
        JSONObject acJson = JSONObject.fromObject(acApi.getWebResponse().getContentAsString());
        assertTrue(acJson.getBoolean("hasRunning"));
        JSONArray acRuns = acJson.getJSONArray("runs");
        assertEquals(3, acRuns.size());

        JSONObject queuedJson = acRuns.getJSONObject(0);
        assertEquals("queued-app", queuedJson.getString("app"));
        assertEquals("QUEUED", queuedJson.getString("status"));
        assertTrue(queuedJson.getBoolean("queued"));
        assertFalse(queuedJson.getString("queueWhy").isBlank());
        long queueId = queuedJson.getLong("queueId");
        assertTrue(queueId > 0L);

        assertEquals("slow-app", acRuns.getJSONObject(1).getString("app"));
        assertEquals("RUNNING", acRuns.getJSONObject(1).getString("status"));

        // #47: hideQueued=true hides QUEUED items
        Page hideQueuedApi = readerWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs?hideQueued=true"));
        assertEquals(200, hideQueuedApi.getWebResponse().getStatusCode());
        JSONArray hideQueuedRuns = JSONObject.fromObject(hideQueuedApi.getWebResponse().getContentAsString())
                .getJSONArray("runs");
        assertEquals(2, hideQueuedRuns.size());
        for (int i = 0; i < hideQueuedRuns.size(); i++) {
            assertFalse(hideQueuedRuns.getJSONObject(i).getBoolean("queued"));
        }

        // FR-20: read-only user receives HTTP 403 on POST api/rebuild and POST api/abort
        Page readerRebuild = postWithCrumb(
                readerWc, "job/AC/fleet-stages/api/rebuild?job=AC/FP-1/payments-api&build=1");
        assertEquals(403, readerRebuild.getWebResponse().getStatusCode());

        Page readerAbort = postWithCrumb(
                readerWc, "job/AC/fleet-stages/api/abort?job=AC/FP-1/slow-app&build=1");
        assertEquals(403, readerAbort.getWebResponse().getStatusCode());

        // FR-20: authorized operator can abort queued item, abort running build, and rebuild completed build
        JenkinsRule.WebClient opWc = newClient();
        opWc.login("operator", "operator");

        Page abortQueued = postWithCrumb(
                opWc, "job/AC/fleet-stages/api/abort?job=AC/FP-1/queued-app&queueId=" + queueId);
        assertEquals(200, abortQueued.getWebResponse().getStatusCode());
        assertTrue(JSONObject.fromObject(abortQueued.getWebResponse().getContentAsString()).getBoolean("ok"));
        Queue.Item afterCancel = j.jenkins.getQueue().getItem(queueId);
        assertTrue(afterCancel == null
                || (afterCancel instanceof Queue.LeftItem && ((Queue.LeftItem) afterCancel).isCancelled()));

        Page abortRunning = postWithCrumb(
                opWc, "job/AC/fleet-stages/api/abort?job=AC/FP-1/slow-app&build=1");
        assertEquals(200, abortRunning.getWebResponse().getStatusCode());
        assertTrue(JSONObject.fromObject(abortRunning.getWebResponse().getContentAsString()).getBoolean("ok"));
        j.assertBuildStatus(Result.ABORTED, j.waitForCompletion(slowRun));

        Page rebuildOk = postWithCrumb(
                opWc, "job/AC/fleet-stages/api/rebuild?job=AC/FP-1/payments-api&build=1");
        assertEquals(200, rebuildOk.getWebResponse().getStatusCode());
        JSONObject rebuildJson = JSONObject.fromObject(rebuildOk.getWebResponse().getContentAsString());
        assertTrue(rebuildJson.getBoolean("ok"));
        assertTrue(rebuildJson.getBoolean("queued"));

        j.waitUntilNoActivity();
        assertNotNull(paymentsJob.getBuildByNumber(2));
    }

    @Test
    public void runActionVisibilityAndSingleRunApi() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");
        WorkflowJob job = fp1.createProject(WorkflowJob.class, "dast");
        job.setDefinition(new CpsFlowDefinition("stage('Scan') { echo 'ok' }", true));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("reader");
        auth.grant(Item.READ).onFolders(ac).to("reader");
        j.jenkins.setAuthorizationStrategy(auth);

        WorkflowRun run1 = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        WorkflowRun run2 = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        assertNotNull(run2);

        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        assertNotNull(cfg);
        assertTrue(cfg.isEnableRunPageView());

        try (ACLContext ignored = ACL.as(User.getById("reader", true))) {
            FleetStagesRunAction action = run1.getAction(FleetStagesRunAction.class);
            assertNotNull(action);
            assertNull(action.getIconFileName());
            assertTrue(action.isEnabled());
        }

        JenkinsRule.WebClient wc = newClient();
        wc.login("reader", "reader");

        Page statusPageEnabled = wc.goTo("job/AC/job/FP-1/job/dast/1/");
        assertEquals(200, statusPageEnabled.getWebResponse().getStatusCode());
        String htmlEnabled = statusPageEnabled.getWebResponse().getContentAsString();
        assertTrue(htmlEnabled.contains("data-run-page=\"true\""));
        assertTrue(htmlEnabled.contains("data-build-number=\"1\""));

        Page singleRunApi = wc.goTo("job/AC/job/FP-1/job/dast/1/fleet-stages/api/runs", "application/json");
        assertEquals(200, singleRunApi.getWebResponse().getStatusCode());
        JSONObject json = JSONObject.fromObject(singleRunApi.getWebResponse().getContentAsString());
        JSONArray runs = json.getJSONArray("runs");
        assertEquals(1, runs.size());
        assertEquals(1, runs.getJSONObject(0).getInt("buildNumber"));
        assertEquals(1, runs.getJSONObject(0).getJSONArray("stages").size());

        cfg.setEnableRunPageView(false);
        try (ACLContext ignored = ACL.as(User.getById("reader", true))) {
            FleetStagesRunAction action = run1.getAction(FleetStagesRunAction.class);
            assertNotNull(action);
            assertFalse(action.isEnabled());
        }

        Page statusPageDisabled = wc.goTo("job/AC/job/FP-1/job/dast/1/");
        assertEquals(200, statusPageDisabled.getWebResponse().getStatusCode());
        assertFalse(statusPageDisabled.getWebResponse().getContentAsString().contains("data-run-page=\"true\""));
    }

    @Test
    public void parameterizedRebuildExposesParamsMasksPasswordsAndSubmitsOverrides() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Params");
        WorkflowJob plainJob = ac.createProject(WorkflowJob.class, "plain-svc");
        plainJob.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'plain' }", true));

        WorkflowJob paramJob = ac.createProject(WorkflowJob.class, "param-svc");
        paramJob.addProperty(new ParametersDefinitionProperty(
                new StringParameterDefinition("BRANCH", "main", "Git branch"),
                new BooleanParameterDefinition("SKIP_TESTS", false, "Skip tests"),
                new ChoiceParameterDefinition("ENV", new String[] { "dev", "stage", "prod" }, "Target env"),
                new PasswordParameterDefinition("API_TOKEN", "initial-secret", "Secret token")));
        paramJob.setDefinition(new CpsFlowDefinition(
                "stage('Build') { echo \"branch=${params.BRANCH} env=${params.ENV} skip=${params.SKIP_TESTS}\" }",
                true));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("reader", "operator");
        auth.grant(Item.READ).onFolders(ac).to("reader", "operator");
        auth.grant(Item.BUILD).onFolders(ac).to("operator");
        j.jenkins.setAuthorizationStrategy(auth);

        j.assertBuildStatusSuccess(plainJob.scheduleBuild2(0));
        j.assertBuildStatusSuccess(paramJob.scheduleBuild2(0));

        JenkinsRule.WebClient opWc = newClient();
        opWc.login("operator", "operator");
        JenkinsRule.WebClient readerWc = newClient();
        readerWc.login("reader", "reader");

        // hasParams is true only for paramJob
        Page runsPage = opWc.getPage(new URL(j.getURL(), "job/AC-Params/fleet-stages/api/runs"));
        JSONArray runs = JSONObject.fromObject(runsPage.getWebResponse().getContentAsString()).getJSONArray("runs");
        boolean sawPlain = false;
        boolean sawParam = false;
        for (int i = 0; i < runs.size(); i++) {
            JSONObject r = runs.getJSONObject(i);
            if ("plain-svc".equals(r.getString("app"))) {
                assertFalse(r.getBoolean("hasParams"));
                sawPlain = true;
            } else if ("param-svc".equals(r.getString("app"))) {
                assertTrue(r.getBoolean("hasParams"));
                sawParam = true;
            }
        }
        assertTrue(sawPlain && sawParam);

        // reader without Item.BUILD gets 403 on rebuild-params
        Page readerParams = readerWc.getPage(
                new URL(j.getURL(), "job/AC-Params/fleet-stages/api/rebuild-params?job=AC-Params/param-svc&build=1"));
        assertEquals(403, readerParams.getWebResponse().getStatusCode());

        // operator gets 200 and password is never leaked
        Page opParams = opWc.getPage(
                new URL(j.getURL(), "job/AC-Params/fleet-stages/api/rebuild-params?job=AC-Params/param-svc&build=1"));
        assertEquals(200, opParams.getWebResponse().getStatusCode());
        String paramsBody = opParams.getWebResponse().getContentAsString();
        assertFalse(paramsBody.contains("initial-secret"));
        JSONArray paramsArr = JSONObject.fromObject(paramsBody).getJSONArray("params");
        assertEquals(4, paramsArr.size());
        assertEquals("main", paramsArr.getJSONObject(0).getString("value"));
        assertEquals("", paramsArr.getJSONObject(3).getString("value"));
        assertTrue(paramsArr.getJSONObject(3).getBoolean("hasPrevious"));

        // Invalid choice rejected with 400
        String badJson = java.net.URLEncoder.encode(
                "{\"ENV\":\"invalid\"}", java.nio.charset.StandardCharsets.UTF_8);
        Page badResp = postWithCrumb(
                opWc, "job/AC-Params/fleet-stages/api/rebuild?job=AC-Params/param-svc&build=1&paramsJson=" + badJson);
        assertEquals(400, badResp.getWebResponse().getStatusCode());

        // Valid overrides trigger build #2 with new values and preserved password
        String goodJson = java.net.URLEncoder.encode(
                "{\"BRANCH\":\"release/v2\",\"SKIP_TESTS\":true,\"ENV\":\"prod\",\"API_TOKEN\":\"\"}",
                java.nio.charset.StandardCharsets.UTF_8);
        Page okResp = postWithCrumb(
                opWc, "job/AC-Params/fleet-stages/api/rebuild?job=AC-Params/param-svc&build=1&paramsJson=" + goodJson);
        assertEquals(200, okResp.getWebResponse().getStatusCode());
        assertTrue(JSONObject.fromObject(okResp.getWebResponse().getContentAsString()).getBoolean("ok"));

        j.waitUntilNoActivity();
        WorkflowRun build2 = paramJob.getBuildByNumber(2);
        assertNotNull(build2);
        j.assertBuildStatusSuccess(build2);
        ParametersAction b2Params = build2.getAction(ParametersAction.class);
        assertNotNull(b2Params);
        assertEquals("release/v2", b2Params.getParameter("BRANCH").getValue());
        assertEquals(Boolean.TRUE, b2Params.getParameter("SKIP_TESTS").getValue());
        assertEquals("prod", b2Params.getParameter("ENV").getValue());
    }

    private JenkinsRule.WebClient newClient() {
        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);
        wc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        return wc;
    }

    private Page postWithCrumb(JenkinsRule.WebClient wc, String relativeUrl) throws Exception {
        WebRequest req = new WebRequest(new URL(j.getURL(), relativeUrl), HttpMethod.POST);
        wc.addCrumb(req);
        return wc.getPage(req);
    }
}
