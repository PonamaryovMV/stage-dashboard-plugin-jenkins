package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.Item;
import hudson.model.ParametersAction;
import hudson.model.Result;
import hudson.model.StringParameterValue;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
 * Integration tests for FR-23 ({@code FLEET_TAG_*} tags, {@code tag=} filter, {@code regex:} search)
 * and FR-12 ({@code GET api/presets}, {@code POST api/save-preset}, {@code POST api/delete-preset}).
 */
public class TagsAndPresetsTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void extractsTagsFiltersRunsAndManagesUserFilterPresets() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");

        WorkflowJob paymentsJob = fp1.createProject(WorkflowJob.class, "payments-api");
        paymentsJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_TEAM = 'payments'\n"
                        + "env.FLEET_TAG_TIER = 'critical'\n"
                        + "stage('Build') { echo 'ok' }\n",
                true));

        WorkflowJob creditsJob = fp1.createProject(WorkflowJob.class, "credits-api");
        creditsJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_TEAM = 'credits'\n"
                        + "stage('Build') { echo 'ok' }\n",
                true));

        j.assertBuildStatusSuccess(paymentsJob.scheduleBuild2(0));
        j.assertBuildStatusSuccess(creditsJob.scheduleBuild2(0));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice");
        auth.grant(Item.READ).onFolders(ac).to("alice");
        j.jenkins.setAuthorizationStrategy(auth);

        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);
        wc.login("alice", "alice");

        // FR-23: availableTags and run.tags returned on unfiltered GET api/runs
        Page allRunsPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        assertEquals(200, allRunsPage.getWebResponse().getStatusCode());
        JSONObject allJson = JSONObject.fromObject(allRunsPage.getWebResponse().getContentAsString());
        JSONArray availableTags = allJson.getJSONArray("availableTags");
        assertTrue(availableTags.contains("TEAM: payments"));
        assertTrue(availableTags.contains("TEAM: credits"));
        assertTrue(availableTags.contains("TIER: critical"));
        assertEquals(2, allJson.getJSONArray("runs").size());

        // FR-23: ?tag=TEAM:+payments filters strictly to payments-api and exposes run.tags map
        String encodedTag = URLEncoder.encode("TEAM: payments", StandardCharsets.UTF_8);
        Page taggedPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs?tag=" + encodedTag));
        assertEquals(200, taggedPage.getWebResponse().getStatusCode());
        JSONObject taggedJson = JSONObject.fromObject(taggedPage.getWebResponse().getContentAsString());
        JSONArray taggedRuns = taggedJson.getJSONArray("runs");
        assertEquals(1, taggedRuns.size());
        JSONObject payRun = taggedRuns.getJSONObject(0);
        assertEquals("payments-api", payRun.getString("app"));
        assertEquals("payments", payRun.getJSONObject("tags").getString("TEAM"));
        assertEquals("critical", payRun.getJSONObject("tags").getString("TIER"));

        // FR-12: presets start empty, save-preset persists with CSRF crumb, regex: search filters runs, delete-preset removes
        Page emptyPresetsPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/presets"));
        assertEquals(200, emptyPresetsPage.getWebResponse().getStatusCode());
        assertTrue(JSONObject.fromObject(emptyPresetsPage.getWebResponse().getContentAsString())
                .getJSONArray("presets").isEmpty());

        String saveUrl = "job/AC/fleet-stages/api/save-preset?name="
                + URLEncoder.encode("PaymentsOnly", StandardCharsets.UTF_8)
                + "&pattern=" + URLEncoder.encode("payments-.*", StandardCharsets.UTF_8);
        Page savePage = postWithCrumb(wc, saveUrl);
        assertEquals(200, savePage.getWebResponse().getStatusCode());
        JSONObject saveJson = JSONObject.fromObject(savePage.getWebResponse().getContentAsString());
        assertTrue(saveJson.getBoolean("ok"));
        JSONArray savedPresets = saveJson.getJSONArray("presets");
        assertEquals(1, savedPresets.size());
        String presetId = savedPresets.getJSONObject(0).getString("id");
        assertFalse(presetId.isBlank());
        assertEquals("PaymentsOnly", savedPresets.getJSONObject(0).getString("name"));
        assertEquals("payments-.*", savedPresets.getJSONObject(0).getString("pattern"));

        Page listPresetsPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/presets"));
        assertEquals(1, JSONObject.fromObject(listPresetsPage.getWebResponse().getContentAsString())
                .getJSONArray("presets").size());

        // FR-23 regex: search matching payments-api only, plus graceful handling of invalid regex
        String regexQuery = URLEncoder.encode("regex:payments-.*", StandardCharsets.UTF_8);
        Page regexPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs?q=" + regexQuery));
        assertEquals(200, regexPage.getWebResponse().getStatusCode());
        JSONArray regexRuns = JSONObject.fromObject(regexPage.getWebResponse().getContentAsString())
                .getJSONArray("runs");
        assertEquals(1, regexRuns.size());
        assertEquals("payments-api", regexRuns.getJSONObject(0).getString("app"));

        String badRegexQuery = URLEncoder.encode("regex:[unclosed(", StandardCharsets.UTF_8);
        Page badRegexPage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs?q=" + badRegexQuery));
        assertEquals(200, badRegexPage.getWebResponse().getStatusCode());

        // Delete preset with CSRF crumb
        Page deletePage = postWithCrumb(
                wc,
                "job/AC/fleet-stages/api/delete-preset?id=" + URLEncoder.encode(presetId, StandardCharsets.UTF_8));
        assertEquals(200, deletePage.getWebResponse().getStatusCode());
        JSONObject deleteJson = JSONObject.fromObject(deletePage.getWebResponse().getContentAsString());
        assertTrue(deleteJson.getBoolean("ok"));
        assertTrue(deleteJson.getJSONArray("presets").isEmpty());

        Page afterDeletePage = wc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/presets"));
        assertTrue(JSONObject.fromObject(afterDeletePage.getWebResponse().getContentAsString())
                .getJSONArray("presets").isEmpty());
    }

    @Test
    public void supportsMultiTagAndOrNegationExclusionsAndMyRuns() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC2");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");

        WorkflowJob paymentsJob = fp1.createProject(WorkflowJob.class, "payments-api");
        paymentsJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_TEAM = 'payments'\n"
                        + "env.FLEET_TAG_TIER = 'critical'\n"
                        + "stage('Build') { echo 'ok' }\n",
                true));

        WorkflowJob creditsJob = fp1.createProject(WorkflowJob.class, "credits-api");
        creditsJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_TEAM = 'credits'\n"
                        + "stage('Build') { echo 'ok' }\n",
                true));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice", "bob");
        auth.grant(Item.READ).onFolders(ac).to("alice", "bob");
        j.jenkins.setAuthorizationStrategy(auth);

        j.assertBuildStatusSuccess(paymentsJob.scheduleBuild2(0, new CauseAction(new Cause.UserIdCause("alice"))));
        j.assertBuildStatusSuccess(creditsJob.scheduleBuild2(0, new CauseAction(new Cause.UserIdCause("bob"))));

        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);
        wc.login("alice", "alice");

        // Multi-tag OR
        String orTags = URLEncoder.encode("TEAM: payments,TEAM: credits", StandardCharsets.UTF_8);
        JSONArray orRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?tag=" + orTags + "&tagMode=or"))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(2, orRuns.size());

        // Multi-tag AND (matching vs non-matching)
        String andMatch = URLEncoder.encode("TEAM: payments,TIER: critical", StandardCharsets.UTF_8);
        JSONArray andMatchRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?tag=" + andMatch + "&tagMode=and"))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(1, andMatchRuns.size());
        assertEquals("payments-api", andMatchRuns.getJSONObject(0).getString("app"));

        String andMiss = URLEncoder.encode("TEAM: credits,TIER: critical", StandardCharsets.UTF_8);
        JSONArray andMissRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?tag=" + andMiss + "&tagMode=and"))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(0, andMissRuns.size());

        // Negated tag !tag
        String negTag = URLEncoder.encode("!TEAM: credits", StandardCharsets.UTF_8);
        JSONArray negRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?tag=" + negTag))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(1, negRuns.size());
        assertEquals("payments-api", negRuns.getJSONObject(0).getString("app"));

        // Excluding query tokens: -status:SUCCESS and !TEAM:credits
        String exStatus = URLEncoder.encode("-status:SUCCESS", StandardCharsets.UTF_8);
        JSONArray exStatusRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?q=" + exStatus))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(0, exStatusRuns.size());

        String exTagQ = URLEncoder.encode("!TEAM:credits", StandardCharsets.UTF_8);
        JSONArray exTagQRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?q=" + exTagQ))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(1, exTagQRuns.size());
        assertEquals("payments-api", exTagQRuns.getJSONObject(0).getString("app"));

        // My Runs (mine=true) returns only alice's run
        JSONArray mineRuns = JSONObject.fromObject(
                wc.getPage(new URL(j.getURL(), "job/AC2/fleet-stages/api/runs?mine=true"))
                        .getWebResponse().getContentAsString()).getJSONArray("runs");
        assertEquals(1, mineRuns.size());
        assertEquals("payments-api", mineRuns.getJSONObject(0).getString("app"));
    }

    @Test
    public void overridesGitBranchAndCommitViaFleetEnvVarsAndParams() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-GIT");
        WorkflowJob envJob = ac.createProject(WorkflowJob.class, "app-env");
        envJob.setDefinition(new CpsFlowDefinition(
                "env.GIT_BRANCH = 'origin/jenkinsfile-repo'\n"
                        + "env.GIT_COMMIT = 'aaaaaaa1111111'\n"
                        + "env.FLEET_GIT_BRANCH = 'origin/feature/app-code'\n"
                        + "env.FLEET_GIT_COMMIT = '1234567890abcdef'\n"
                        + "stage('Build') { echo 'ok' }\n",
                true));
        WorkflowRun envRun = j.assertBuildStatusSuccess(envJob.scheduleBuild2(0));
        var envDto = StageTreeExtractor.extractRunGraph(envRun, "AC-GIT");
        assertEquals("feature/app-code", envDto.getGitBranch());
        assertEquals("1234567", envDto.getGitCommitShort());

        WorkflowJob paramJob = ac.createProject(WorkflowJob.class, "app-param");
        paramJob.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'ok' }\n", true));
        WorkflowRun paramRun = j.assertBuildStatusSuccess(paramJob.scheduleBuild2(
                0,
                new ParametersAction(
                        new StringParameterValue("FLEET_GIT_BRANCH", "refs/remotes/origin/release/1.0"),
                        new StringParameterValue("FLEET_GIT_COMMIT", "fedcba9876543210"))));
        var paramDto = StageTreeExtractor.extractRunGraph(paramRun, "AC-GIT");
        assertEquals("release/1.0", paramDto.getGitBranch());
        assertEquals("fedcba9", paramDto.getGitCommitShort());
    }

    @Test
    public void availableTagsIncludesAllFolderTagsWhenStatusFiltered() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-StatusTags");
        Folder fp = ac.createProject(Folder.class, "FP1");

        WorkflowJob okJob = fp.createProject(WorkflowJob.class, "ok-app");
        okJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_ENV = 'prod'\n"
                        + "stage('Build') { echo 'ok' }\n",
                true));

        WorkflowJob failJob = fp.createProject(WorkflowJob.class, "fail-app");
        failJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_ENV = 'staging'\n"
                        + "stage('Build') { error 'boom' }\n",
                true));

        j.assertBuildStatusSuccess(okJob.scheduleBuild2(0));
        j.assertBuildStatus(Result.FAILURE, failJob.scheduleBuild2(0));

        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);

        Page failedPage = wc.getPage(new URL(j.getURL(), "job/AC-StatusTags/fleet-stages/api/runs?status=FAILED"));
        assertEquals(200, failedPage.getWebResponse().getStatusCode());
        JSONObject failedJson = JSONObject.fromObject(failedPage.getWebResponse().getContentAsString());
        assertEquals(1, failedJson.getJSONArray("runs").size());
        assertEquals("fail-app", failedJson.getJSONArray("runs").getJSONObject(0).getString("app"));
        JSONArray availableTags = failedJson.getJSONArray("availableTags");
        assertTrue(availableTags.contains("ENV: prod"));
        assertTrue(availableTags.contains("ENV: staging"));
    }

    @Test
    public void extractsDeclarativeEnvironmentGitUrlsAndTags() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Decl");
        Folder fp = ac.createProject(Folder.class, "qa-at");

        WorkflowJob declJob = fp.createProject(WorkflowJob.class, "decl-app");
        declJob.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  parameters {\n"
                        + "    password(name: 'API_TOKEN', defaultValue: 'secret', description: 'secret')\n"
                        + "  }\n"
                        + "  environment {\n"
                        + "    FLEET_GIT_BRANCH     = 'feature/oauth-pkce'\n"
                        + "    FLEET_GIT_BRANCH_URL = 'https://git.example.com/org/repo/tree/feature/oauth-pkce'\n"
                        + "    FLEET_GIT_COMMIT     = '8f3a91c'\n"
                        + "    FLEET_GIT_COMMIT_URL = 'https://git.example.com/org/repo/commit/8f3a91c'\n"
                        + "    FLEET_TAG_ENV        = 'stage'\n"
                        + "  }\n"
                        + "  stages {\n"
                        + "    stage('Checkout') { steps { echo 'ok' } }\n"
                        + "  }\n"
                        + "}\n",
                true));

        j.assertBuildStatusSuccess(declJob.scheduleBuild2(0));

        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);

        Page page = wc.getPage(new URL(j.getURL(), "job/AC-Decl/fleet-stages/api/runs"));
        assertEquals(200, page.getWebResponse().getStatusCode());
        JSONObject json = JSONObject.fromObject(page.getWebResponse().getContentAsString());
        assertTrue(json.getJSONArray("availableTags").contains("ENV: stage"));

        JSONObject run = json.getJSONArray("runs").getJSONObject(0);
        assertEquals("feature/oauth-pkce", run.getString("gitBranch"));
        assertEquals("https://git.example.com/org/repo/tree/feature/oauth-pkce", run.getString("gitBranchUrl"));
        assertEquals("8f3a91c", run.getString("gitCommitShort"));
        assertEquals("https://git.example.com/org/repo/commit/8f3a91c", run.getString("gitCommitUrl"));
        assertEquals("stage", run.getJSONObject("tags").getString("ENV"));
    }

    private Page postWithCrumb(JenkinsRule.WebClient wc, String relativeUrl) throws Exception {
        WebRequest req = new WebRequest(new URL(j.getURL(), relativeUrl), HttpMethod.POST);
        wc.addCrumb(req);
        return wc.getPage(req);
    }
}
