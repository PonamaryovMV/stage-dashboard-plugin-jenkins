package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Item;
import io.jenkins.plugins.fleetstages.model.StageLogDto;
import io.jenkins.plugins.fleetstages.model.StageLogSegmentDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import jenkins.model.Jenkins;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.htmlunit.Page;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for {@link StageLogService} and {@code GET api/stage-log} RBAC enforcement.
 */
public class StageLogServiceTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void extractsStageScopedLogsRespectsMaxBytesAndEnforcesRbac() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");
        WorkflowJob job = fp1.createProject(WorkflowJob.class, "log-app");
        job.setDefinition(new CpsFlowDefinition(
                "stage('Build') {\n"
                        + "  echo 'line-alpha'\n"
                        + "  echo 'line-beta'\n"
                        + "  echo 'line-gamma'\n"
                        + "}\n"
                        + "stage('Deploy') {\n"
                        + "  echo((1..2800).collect { \"deploy-line-${it}-payload-0123456789abcdef0123456789abcdef\" }.join('\\n'))\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        List<StageNodeDto> stages = StageTreeExtractor.extractStages(run);
        assertEquals(2, stages.size());
        String buildNodeId = stages.get(0).getNodeId();
        String deployNodeId = stages.get(1).getNodeId();

        // 1. Direct service call scopes to requested stage without leaking sibling stage logs
        StageLogDto buildLog = StageLogService.getStageLog(run, buildNodeId);
        assertEquals("AC/FP-1/log-app", buildLog.getJobFullName());
        assertEquals(1, buildLog.getBuildNumber());
        assertEquals(buildNodeId, buildLog.getNodeId());
        assertEquals("Build", buildLog.getStageName());
        assertFalse(buildLog.isTruncated());
        String joinedBuildLines = String.join("\n", buildLog.getLines());
        assertTrue(joinedBuildLines.contains("line-alpha"));
        assertTrue(joinedBuildLines.contains("line-gamma"));
        assertFalse(joinedBuildLines.contains("deploy-line-"));

        List<StageLogSegmentDto> buildSegments = buildLog.getSegments();
        assertTrue("Expected >= 3 step segments for Build stage", buildSegments.size() >= 3);
        StageLogSegmentDto firstSeg = buildSegments.get(0);
        assertFalse(firstSeg.getStepId().isBlank());
        assertEquals("echo", firstSeg.getCommand());
        assertEquals("echo line-alpha", firstSeg.getFullCommand());
        assertEquals("SUCCESS", firstSeg.getStatus());
        assertTrue(firstSeg.getDurationMillis() >= 0L);
        assertTrue(String.join("\n", firstSeg.getLines()).contains("line-alpha"));

        // 2. maxBytes truncates to trailing lines within byte budget
        int budget = 120;
        StageLogDto truncatedLog = StageLogService.getStageLog(run, deployNodeId, budget);
        assertTrue(truncatedLog.isTruncated());
        assertFalse(truncatedLog.getLines().isEmpty());
        String joinedDeploy = String.join("\n", truncatedLog.getLines());
        assertTrue(joinedDeploy.getBytes(StandardCharsets.UTF_8).length <= budget);
        assertTrue(joinedDeploy.contains("deploy-line-2800-payload"));

        // 3. REST endpoint GET api/stage-log + RBAC
        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice", "bob", "carol");
        auth.grant(Item.READ).onFolders(ac).to("alice");
        auth.grant(Item.READ).onItems(ac).to("carol");
        j.jenkins.setAuthorizationStrategy(auth);

        JenkinsRule.WebClient aliceWc = j.createWebClient();
        aliceWc.getOptions().setJavaScriptEnabled(false);
        aliceWc.getOptions().setCssEnabled(false);
        aliceWc.login("alice", "alice");
        Page okPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId=" + buildNodeId));
        assertEquals(200, okPage.getWebResponse().getStatusCode());
        assertTrue(okPage.getWebResponse().getContentType().contains("application/json"));

        JSONObject json = JSONObject.fromObject(okPage.getWebResponse().getContentAsString());
        assertEquals("AC/FP-1/log-app", json.getString("jobFullName"));
        assertEquals(1, json.getInt("buildNumber"));
        assertEquals(buildNodeId, json.getString("nodeId"));
        assertEquals("Build", json.getString("stageName"));
        assertFalse(json.getBoolean("truncated"));
        JSONArray lines = json.getJSONArray("lines");
        boolean foundBeta = false;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.getString(i).contains("line-beta")) {
                foundBeta = true;
                break;
            }
        }
        assertTrue(foundBeta);

        JSONArray segments = json.getJSONArray("segments");
        assertTrue(segments.size() >= 3);
        JSONObject firstSegJson = segments.getJSONObject(0);
        assertEquals("echo", firstSegJson.getString("command"));
        assertEquals("SUCCESS", firstSegJson.getString("status"));
        assertTrue(firstSegJson.getLong("durationMillis") >= 0L);
        assertTrue(firstSegJson.getJSONArray("lines").getString(0).contains("line-alpha"));

        // Default 128KB cap truncates >160KB deploy log; full=true returns full log beyond 128KB
        Page defaultDeployPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId=" + deployNodeId));
        assertEquals(200, defaultDeployPage.getWebResponse().getStatusCode());
        JSONObject defaultDeployJson = JSONObject.fromObject(defaultDeployPage.getWebResponse().getContentAsString());
        assertTrue(defaultDeployJson.getBoolean("truncated"));
        String defaultDeployBody = defaultDeployPage.getWebResponse().getContentAsString();
        assertTrue(defaultDeployBody.contains("deploy-line-2800-payload"));
        assertFalse(defaultDeployBody.contains("deploy-line-1-payload"));

        Page fullDeployPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId="
                        + deployNodeId + "&full=true"));
        assertEquals(200, fullDeployPage.getWebResponse().getStatusCode());
        JSONObject fullDeployJson = JSONObject.fromObject(fullDeployPage.getWebResponse().getContentAsString());
        assertFalse(fullDeployJson.getBoolean("truncated"));
        String fullDeployBody = fullDeployPage.getWebResponse().getContentAsString();
        assertTrue(fullDeployBody.contains("deploy-line-1-payload"));
        assertTrue(fullDeployBody.contains("deploy-line-2800-payload"));
        assertTrue(fullDeployJson.getJSONArray("lines").size() >= 2800);
        assertTrue(fullDeployBody.getBytes(StandardCharsets.UTF_8).length > StageLogService.DEFAULT_MAX_BYTES);

        // Invalid parameters return HTTP 400
        aliceWc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        Page badReq = aliceWc.getPage(new URL(
                j.getURL(), "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=0&nodeId="));
        assertEquals(400, badReq.getWebResponse().getStatusCode());

        // Bob lacks Item.READ on AC -> HTTP 403/404, no log leakage
        JenkinsRule.WebClient bobWc = j.createWebClient();
        bobWc.getOptions().setJavaScriptEnabled(false);
        bobWc.getOptions().setCssEnabled(false);
        bobWc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        bobWc.login("bob", "bob");
        Page bobPage = bobWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId=" + buildNodeId));
        int bobStatus = bobPage.getWebResponse().getStatusCode();
        assertTrue("Expected 403 or 404 for bob, got " + bobStatus, bobStatus == 403 || bobStatus == 404);
        assertFalse(bobPage.getWebResponse().getContentAsString().contains("line-alpha"));

        // Carol has READ on AC only (no READ on FP-1/log-app) -> HTTP 403/404, no log leakage
        JenkinsRule.WebClient carolWc = j.createWebClient();
        carolWc.getOptions().setJavaScriptEnabled(false);
        carolWc.getOptions().setCssEnabled(false);
        carolWc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        carolWc.login("carol", "carol");
        Page carolPage = carolWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId=" + buildNodeId));
        int carolStatus = carolPage.getWebResponse().getStatusCode();
        assertTrue("Expected 403 or 404 for carol, got " + carolStatus, carolStatus == 403 || carolStatus == 404);
        assertFalse(carolPage.getWebResponse().getContentAsString().contains("line-alpha"));

        // 4. Incremental startByte cursor (#A16)
        long totalNextByte = json.getLong("nextByte");
        assertTrue("Expected nextByte > 0", totalNextByte > 0L);
        assertFalse(json.getBoolean("reset"));

        Page sameCursorPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId="
                        + buildNodeId + "&startByte=" + totalNextByte));
        assertEquals(200, sameCursorPage.getWebResponse().getStatusCode());
        JSONObject sameCursorJson = JSONObject.fromObject(sameCursorPage.getWebResponse().getContentAsString());
        assertFalse(sameCursorJson.getBoolean("reset"));
        assertEquals(0, sameCursorJson.getJSONArray("lines").size());
        assertEquals(totalNextByte, sameCursorJson.getLong("nextByte"));

        long partialStart = Math.max(0L, totalNextByte - 12L);
        Page deltaPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId="
                        + buildNodeId + "&startByte=" + partialStart));
        assertEquals(200, deltaPage.getWebResponse().getStatusCode());
        JSONObject deltaJson = JSONObject.fromObject(deltaPage.getWebResponse().getContentAsString());
        assertFalse(deltaJson.getBoolean("reset"));
        assertTrue(deltaJson.getJSONArray("lines").size() >= 1);
        assertEquals(totalNextByte, deltaJson.getLong("nextByte"));

        Page overflowPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log?job=AC/FP-1/log-app&build=1&nodeId="
                        + buildNodeId + "&startByte=" + (totalNextByte + 500L)));
        assertEquals(200, overflowPage.getWebResponse().getStatusCode());
        JSONObject overflowJson = JSONObject.fromObject(overflowPage.getWebResponse().getContentAsString());
        assertTrue(overflowJson.getBoolean("reset"));
        assertTrue(overflowJson.getJSONArray("lines").size() >= 3);

        // 5. Raw stage log download endpoint + RBAC (#A55)
        Page rawPage = aliceWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log-raw?job=AC/FP-1/log-app&build=1&nodeId=" + buildNodeId));
        assertEquals(200, rawPage.getWebResponse().getStatusCode());
        assertTrue(rawPage.getWebResponse().getContentType().contains("text/plain"));
        String disp = rawPage.getWebResponse().getResponseHeaderValue("Content-Disposition");
        assertTrue("Expected attachment .log disposition, got " + disp,
                disp != null && disp.contains("attachment") && disp.contains(".log"));
        String rawText = rawPage.getWebResponse().getContentAsString();
        assertTrue(rawText.contains("line-alpha"));
        assertTrue(rawText.contains("line-gamma"));

        Page bobRawPage = bobWc.getPage(new URL(
                j.getURL(),
                "job/AC/fleet-stages/api/stage-log-raw?job=AC/FP-1/log-app&build=1&nodeId=" + buildNodeId));
        int bobRawStatus = bobRawPage.getWebResponse().getStatusCode();
        assertTrue("Expected 403 or 404 for bob raw, got " + bobRawStatus, bobRawStatus == 403 || bobRawStatus == 404);
    }

    @Test
    public void capsUltraLongSingleLineWithoutNewlines() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "huge-line-app");
        int hugeLen = StageLogService.MAX_LINE_CHARS + 5000;
        job.setDefinition(new CpsFlowDefinition(
                "stage('Huge') {\n"
                        + "  echo('X'.multiply(" + hugeLen + "))\n"
                        + "}\n",
                true));
        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        List<StageNodeDto> stages = StageTreeExtractor.extractStages(run);
        assertEquals(1, stages.size());

        StageLogDto dto = StageLogService.getStageLog(run, stages.get(0).getNodeId(), StageLogService.FULL_MAX_BYTES);
        assertFalse(dto.getLines().isEmpty());
        String line = dto.getLines().get(0);
        assertTrue("Expected line to be capped near MAX_LINE_CHARS, was " + line.length(),
                line.length() <= StageLogService.MAX_LINE_CHARS + 64);
        assertTrue("Expected truncation marker, got: " + line.substring(Math.max(0, line.length() - 60)),
                line.contains("[line truncated,"));
    }

    @Test
    public void scopesParentHubLogsToOwnStepsAndPrioritizesFailedErrorSummary() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "nested-hub-app");
        job.setDefinition(new CpsFlowDefinition(
                "stage('Build') {\n"
                        + "  echo 'parent-own-step-before'\n"
                        + "  parallel(\n"
                        + "    'api': {\n"
                        + "      stage('Build: api') {\n"
                        + "        echo 'inner-api-line'\n"
                        + "        catchError(buildResult: 'UNSTABLE', stageResult: 'UNSTABLE') {\n"
                        + "          error 'WARNING: outdated base image'\n"
                        + "        }\n"
                        + "      }\n"
                        + "    },\n"
                        + "    'worker': {\n"
                        + "      stage('Build: worker') {\n"
                        + "        echo 'inner-worker-line'\n"
                        + "        error 'worker compile failed'\n"
                        + "      }\n"
                        + "    }\n"
                        + "  )\n"
                        + "}\n",
                true));
        WorkflowRun run = j.assertBuildStatus(hudson.model.Result.FAILURE, job.scheduleBuild2(0));
        List<StageNodeDto> stages = StageTreeExtractor.extractStages(run);
        assertEquals(1, stages.size());
        StageNodeDto buildStage = stages.get(0);
        assertEquals("FAILED", buildStage.getStatus());
        assertTrue("Expected FAILED summary over caught UNSTABLE warning, got: " + buildStage.getErrorSummary(),
                buildStage.getErrorSummary() != null && buildStage.getErrorSummary().contains("worker compile failed"));

        StageLogDto parentLog = StageLogService.getStageLog(run, buildStage.getNodeId());
        String joinedParent = String.join("\n", parentLog.getLines());
        assertTrue("Expected parent's own step before parallel", joinedParent.contains("parent-own-step-before"));
        assertFalse("Did not expect inner api stage logs in parent hub", joinedParent.contains("inner-api-line"));
        assertFalse("Did not expect inner worker stage logs in parent hub", joinedParent.contains("inner-worker-line"));
    }
}
