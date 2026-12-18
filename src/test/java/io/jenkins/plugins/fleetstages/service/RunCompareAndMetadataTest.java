package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import hudson.model.InvisibleAction;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.junit.Test;

/**
 * Unit tests for Batch 11 features: #A46 (startTimeMillis), #A50 (RunCompareService),
 * #A52 (JUnit test summary extraction), and #A73 (stage description cloning/JSON).
 */
public class RunCompareAndMetadataTest {

    @Test
    public void comparesBuildsStagesCommitsAndTests() {
        StageNodeDto bBuild = stage("Build", "SUCCESS", 4000L, null);
        StageNodeDto bTest = stage("Test", "SUCCESS", 10_000L, null);
        StageNodeDto bLegacy = stage("OldStage", "SUCCESS", 2000L, null);
        RunGraphDto base = new RunGraphDto(
                "svc#10", "fp", "svc", "demo/svc", "/job/svc/", 10, "/job/svc/10/",
                "SUCCESS", false, 1000L, 16_000L, null, 0, List.of(bBuild, bTest, bLegacy));
        base.setGitBranch("main");
        base.setGitCommitShort("aaa1111");
        base.setTestSummary(100, 0, 2);

        StageNodeDto tBuild = stage("Build", "SUCCESS", 10_000L, null);
        StageNodeDto tTest = stage("Test", "FAILED", 11_000L, "AssertionError");
        StageNodeDto tNew = stage("Canary", "SUCCESS", 3000L, null);
        RunGraphDto target = new RunGraphDto(
                "svc#11", "fp", "svc", "demo/svc", "/job/svc/", 11, "/job/svc/11/",
                "FAILED", false, 50_000L, 24_000L, null, 0, List.of(tBuild, tTest, tNew));
        target.setGitBranch("main");
        target.setGitCommitShort("bbb2222");
        target.setTestSummary(100, 3, 2);

        JSONObject diff = RunCompareService.compare(target, base, "lastSuccess");
        assertEquals("lastSuccess", diff.getString("mode"));
        assertEquals(8000L, diff.getLong("durationDeltaMillis"));
        assertTrue(diff.getBoolean("commitChanged"));
        assertFalse(diff.getBoolean("branchChanged"));

        JSONObject summary = diff.getJSONObject("summary");
        assertEquals(1, summary.getInt("slowerCount"));
        assertEquals(1, summary.getInt("regressedCount"));
        assertEquals(1, summary.getInt("addedCount"));
        assertEquals(1, summary.getInt("removedCount"));

        JSONArray stages = diff.getJSONArray("stages");
        assertEquals(4, stages.size());
        assertEquals("SLOWER", stages.getJSONObject(0).getString("changeType"));
        assertEquals("REGRESSED", stages.getJSONObject(1).getString("changeType"));
        assertEquals("AssertionError", stages.getJSONObject(1).getString("targetErrorSummary"));
        assertEquals("ADDED", stages.getJSONObject(2).getString("changeType"));
        assertEquals("REMOVED", stages.getJSONObject(3).getString("changeType"));
    }

    @Test
    public void comparesGracefullyWhenNoBaselineExists() {
        RunGraphDto target = new RunGraphDto(
                "svc#1", "fp", "svc", "demo/svc", "/job/svc/", 1, "/job/svc/1/",
                "SUCCESS", false, 1000L, 5000L, null, 0, Collections.emptyList());
        JSONObject diff = RunCompareService.compare(target, null, "previous");
        assertEquals("previous", diff.getString("mode"));
        assertTrue(diff.getJSONArray("stages").isEmpty());
    }

    @Test
    public void serializesTestSummaryAndStageStartTimeAndDescription() {
        StageNodeDto st = stage("Canary Gate", "SUCCESS", 3000L, null);
        st.setStartTimeMillis(1_700_000_005_000L);
        st.setDescription("Validates canary SLOs before 100% traffic shift");

        List<StageNodeDto> cloned = DownstreamSupport.cloneStages(List.of(st));
        assertEquals(1_700_000_005_000L, cloned.get(0).getStartTimeMillis());
        assertEquals("Validates canary SLOs before 100% traffic shift", cloned.get(0).getDescription());

        JSONObject stJson = cloned.get(0).toJson();
        assertEquals(1_700_000_005_000L, stJson.getLong("startTimeMillis"));
        assertEquals("Validates canary SLOs before 100% traffic shift", stJson.getString("description"));

        RunGraphDto run = new RunGraphDto(
                "svc#2", "fp", "svc", "demo/svc", "/job/svc/", 2, "/job/svc/2/",
                "UNSTABLE", false, 1000L, 5000L, null, 0, cloned);
        run.setTestSummary(50, 2, 3);
        RunGraphDto copy = run.withScopeAndPermissions("svc#2", "fp", false, true);
        JSONObject testJson = copy.toJson().getJSONObject("testSummary");
        assertNotNull(testJson);
        assertEquals(50, testJson.getInt("total"));
        assertEquals(2, testJson.getInt("failed"));
        assertEquals(3, testJson.getInt("skipped"));
        assertEquals(45, testJson.getInt("passed"));

        // Non-test actions return null from extractTestSummary
        assertNull(RunMetadataExtractor.extractTestSummary(List.of(new DummyNonTestAction())));
    }

    private static StageNodeDto stage(String name, String status, long dur, String err) {
        return new StageNodeDto("n-" + name, name, status, dur, "default", err, Collections.emptyList(), 0);
    }

    private static final class DummyNonTestAction extends InvisibleAction {
    }
}
