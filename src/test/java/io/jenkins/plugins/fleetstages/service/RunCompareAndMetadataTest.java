package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import hudson.model.Cause;
import hudson.model.InvisibleAction;
import hudson.model.ParametersAction;
import hudson.model.StringParameterValue;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    @Test
    public void validatesAndSerializesGitUrls() {
        assertEquals(
                "https://github.com/org/repo/tree/main",
                RunMetadataExtractor.sanitizeHttpUrl("  https://github.com/org/repo/tree/main  "));
        assertEquals(
                "http://git.internal/repo/commit/abc1234",
                RunMetadataExtractor.sanitizeHttpUrl("http://git.internal/repo/commit/abc1234"));
        assertEquals(
                "HTTPS://gitlab.example.com/g/r/-/tree/feat?x=1#top",
                RunMetadataExtractor.sanitizeHttpUrl("HTTPS://gitlab.example.com/g/r/-/tree/feat?x=1#top"));

        assertNull(RunMetadataExtractor.sanitizeHttpUrl(null));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("   "));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("javascript:alert(1)"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("JAVASCRIPT:alert(1)"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("data:text/html,<script>alert(1)</script>"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("ftp://example.com/repo"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("http:///no-host"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("https://example.com/bad path"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("https://example.com/a\nb"));
        assertNull(RunMetadataExtractor.sanitizeHttpUrl("not a url"));

        RunGraphDto run = new RunGraphDto(
                "svc#3", "fp", "svc", "demo/svc", "/job/svc/", 3, "/job/svc/3/",
                "SUCCESS", false, 1000L, 5000L, null, 0, Collections.emptyList());
        JSONObject withoutUrls = run.toJson();
        assertFalse(withoutUrls.containsKey("gitBranchUrl"));
        assertFalse(withoutUrls.containsKey("gitCommitUrl"));

        run.setGitBranch("main");
        run.setGitCommitShort("abc1234");
        run.setGitBranchUrl("https://github.com/org/repo/tree/main");
        run.setGitCommitUrl("https://github.com/org/repo/commit/abc1234");
        RunGraphDto copy = run.withScopeAndPermissions("svc#3", "fp", false, true);
        assertEquals("https://github.com/org/repo/tree/main", copy.getGitBranchUrl());
        assertEquals("https://github.com/org/repo/commit/abc1234", copy.getGitCommitUrl());

        JSONObject withUrls = copy.toJson();
        assertEquals("main", withUrls.getString("gitBranch"));
        assertEquals("abc1234", withUrls.getString("gitCommitShort"));
        assertEquals("https://github.com/org/repo/tree/main", withUrls.getString("gitBranchUrl"));
        assertEquals("https://github.com/org/repo/commit/abc1234", withUrls.getString("gitCommitUrl"));
    }

    @Test
    public void extractsBuildUserFromCausesAndParams() {
        Cause.UserIdCause directUser = new Cause.UserIdCause("jadmin") {
            @Override
            public String getUserName() {
                return "Jenkins Admin";
            }
        };
        assertEquals("Jenkins Admin", RunMetadataExtractor.extractBuildUserFromCauses(List.of(directUser), 0));

        Cause.UpstreamCause nestedUpstream = createUpstreamCause(List.of(directUser));
        assertEquals("Jenkins Admin", RunMetadataExtractor.extractBuildUserFromCauses(List.of(nestedUpstream), 0));

        assertNull(RunMetadataExtractor.extractBuildUserFromCauses(List.of(new Cause.RemoteCause("ci.example.com", "hook")), 0));

        ParametersAction params = new ParametersAction(new StringParameterValue("BUILD_USER", "Custom User"));
        assertEquals("Custom User", RunMetadataExtractor.extractBuildUserFromQueueItem(List.of(nestedUpstream), params));

        RunGraphDto dto = new RunGraphDto(
                "svc#4", "fp", "svc", "demo/svc", "/job/svc/", 4, "/job/svc/4/",
                "SUCCESS", false, 1000L, 5000L, null, 0, Collections.emptyList());
        assertFalse(dto.toJson().containsKey("buildUser"));

        dto.setBuildUser("Jenkins Admin");
        RunGraphDto copy = dto.withScopeAndPermissions("svc#4", "fp", false, true);
        assertEquals("Jenkins Admin", copy.getBuildUser());
        assertEquals("Jenkins Admin", copy.toJson().getString("buildUser"));
    }

    @Test
    public void parsesWithEnvOverrideCollectionsSafely() {
        Map<String, String> parsed = new LinkedHashMap<>();
        RunMetadataExtractor.parseEnvOverrideCollection(Arrays.asList(
                "FLEET_GIT_BRANCH=feature/oauth-pkce",
                "FLEET_GIT_BRANCH_URL=https://git.example.com/org/repo/tree/feature/oauth-pkce?ref=a&b=2",
                "FLEET_GIT_COMMIT=8f3a91c",
                "FLEET_GIT_COMMIT_URL=https://git.example.com/org/repo/commit/8f3a91c",
                "PATH+EXTRA=/usr/local/bin",
                new Object(),
                "INVALID_ENTRY_NO_EQUALS",
                "=missingKey"), parsed);
        assertEquals("feature/oauth-pkce", parsed.get("FLEET_GIT_BRANCH"));
        assertEquals("https://git.example.com/org/repo/tree/feature/oauth-pkce?ref=a&b=2", parsed.get("FLEET_GIT_BRANCH_URL"));
        assertEquals("8f3a91c", parsed.get("FLEET_GIT_COMMIT"));
        assertEquals("https://git.example.com/org/repo/commit/8f3a91c", parsed.get("FLEET_GIT_COMMIT_URL"));
        assertEquals("/usr/local/bin", parsed.get("PATH"));
        assertEquals(5, parsed.size());
    }

    private static Cause.UpstreamCause createUpstreamCause(List<Cause> upstreamCauses) {
        try {
            Constructor<Cause.UpstreamCause> ctor = Cause.UpstreamCause.class.getDeclaredConstructor(
                    String.class, int.class, String.class, List.class);
            ctor.setAccessible(true);
            return ctor.newInstance(
                    "fleet-demo/fp-payments/demo-parent-pipe1", 3, "/job/demo-parent-pipe1/3/", upstreamCauses);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    private static StageNodeDto stage(String name, String status, long dur, String err) {
        return new StageNodeDto("n-" + name, name, status, dur, "default", err, Collections.emptyList(), 0);
    }

    private static final class DummyNonTestAction extends InvisibleAction {
    }
}
