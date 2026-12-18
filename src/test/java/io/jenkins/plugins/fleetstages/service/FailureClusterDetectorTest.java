package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.jenkins.plugins.fleetstages.model.DownstreamRunDto;
import io.jenkins.plugins.fleetstages.model.FailureClusterDto;
import io.jenkins.plugins.fleetstages.model.ParallelBranchDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONObject;
import org.junit.Test;

/**
 * Unit tests for {@link FailureClusterDetector} (FR-09 error normalization and clustering).
 */
public class FailureClusterDetectorTest {

    @Test
    public void normalizesUuidsTimestampsUrlsPortsAndDigits() {
        assertNull(FailureClusterDetector.normalizeError(null));
        assertNull(FailureClusterDetector.normalizeError("   \n\t "));

        assertEquals(
                "Pod <UUID> failed",
                FailureClusterDetector.normalizeError(
                        "Pod 123e4567-e89b-12d3-a456-426614174000 failed"));
        assertEquals(
                "<TIME> error at <TIME>",
                FailureClusterDetector.normalizeError(
                        "2026-12-12T18:45:10.123Z error at 12:34:56"));
        assertEquals(
                "HTTP <N> at <URL> build #<N> on :<PORT>",
                FailureClusterDetector.normalizeError(
                        "HTTP 504 at https://sonar.corp:9000/api/v1 build #412 on :8080"));
    }

    @Test
    public void clustersRepeatedFailuresIgnoresSinglesAndSortsDescending() {
        assertTrue(FailureClusterDetector.detect(null).isEmpty());
        assertTrue(FailureClusterDetector.detect(Collections.emptyList()).isEmpty());

        RunGraphDto payFail = runWithStages("payments-api", "FAILED", List.of(
                stage("SCA", "FAILED", "HTTP 504 at https://sonar.corp/a build #11"),
                stage("Build", "FAILED", "Exit code 1 at 10:00:01")));
        RunGraphDto credFail = runWithStages("credits-api", "FAILED", List.of(
                stage("SCA", "FAILED", "HTTP 504 at https://sonar.corp/b build #99"),
                stage("Build", "FAILED", "Exit code 2 at 10:05:02")));
        RunGraphDto ordFail = runWithStages("orders-api", "FAILED", List.of(
                stage("SCA", "FAILED", "Unique OOMKilled"),
                stage("Build", "FAILED", "Exit code 3 at 10:09:09")));

        // Nested parallel branch unstable stages cluster too
        StageNodeDto parallelChecks = new StageNodeDto(
                "10", "Checks", "UNSTABLE", 100L, "shield", null,
                Collections.emptyList(),
                List.of(new ParallelBranchDto("gate", List.of(
                        stage("Quality Gate", "UNSTABLE", "Coverage 74% < 80%")))),
                0);
        RunGraphDto authUnstable = runWithStages("auth-svc", "UNSTABLE", List.of(parallelChecks));
        RunGraphDto gwUnstable = runWithStages("gw-svc", "UNSTABLE", List.of(
                stage("Quality Gate", "UNSTABLE", "Coverage 76% < 80%")));

        // Success runs are never clustered
        RunGraphDto okRun = runWithStages("ok-svc", "SUCCESS", List.of(
                stage("Build", "SUCCESS", "Exit code 0 at 11:00:00")));

        List<FailureClusterDto> clusters = FailureClusterDetector.detect(
                List.of(payFail, credFail, ordFail, authUnstable, gwUnstable, okRun));

        assertEquals(3, clusters.size());

        // Highest count (3) comes first: Build
        FailureClusterDto buildCluster = clusters.get(0);
        assertEquals("Build", buildCluster.getStageName());
        assertEquals(3, buildCluster.getCount());
        assertEquals("Exit code <N> at <TIME>", buildCluster.getNormalizedError());
        assertEquals(List.of("payments-api", "credits-api", "orders-api"), buildCluster.getApps());
        assertEquals("regex:(payments-api|credits-api|orders-api)", buildCluster.getFilterQuery());

        // Count=2 sorted alphabetically by stageName: Quality Gate before SCA
        FailureClusterDto gateCluster = clusters.get(1);
        assertEquals("Quality Gate", gateCluster.getStageName());
        assertEquals(2, gateCluster.getCount());
        assertEquals("Coverage <N>% < <N>%", gateCluster.getNormalizedError());
        assertEquals(List.of("auth-svc", "gw-svc"), gateCluster.getApps());

        FailureClusterDto scaCluster = clusters.get(2);
        assertEquals("SCA", scaCluster.getStageName());
        assertEquals(2, scaCluster.getCount());
        assertEquals("HTTP <N> at <URL> build #<N>", scaCluster.getNormalizedError());
        assertEquals(List.of("payments-api", "credits-api"), scaCluster.getApps());

        JSONObject json = scaCluster.toJson();
        assertEquals("SCA", json.getString("stageName"));
        assertEquals(2, json.getInt("count"));
        assertEquals("regex:(payments-api|credits-api)", json.getString("filterQuery"));
    }

    @Test
    public void largeClusterOver25AppsUsesAppsFilterQuery() {
        List<RunGraphDto> runs = new java.util.ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            String app = String.format("service-microservice-%02d", i);
            runs.add(runWithStages(app, "FAILED", List.of(stage("Deploy", "FAILED", "Timeout 5000ms"))));
        }
        List<FailureClusterDto> clusters = FailureClusterDetector.detect(runs);
        assertEquals(1, clusters.size());
        FailureClusterDto cluster = clusters.get(0);
        assertEquals(30, cluster.getCount());
        assertTrue("Expected apps: prefix for >256-char query, got: " + cluster.getFilterQuery(),
                cluster.getFilterQuery().startsWith("apps:"));
        assertTrue(cluster.getFilterQuery().contains("service-microservice-01"));
        assertTrue(cluster.getFilterQuery().contains("service-microservice-30"));
    }

    @Test
    public void clustersRecurringFailuresInsideDownstreamBuildsAndSkipsRestricted() {
        DownstreamRunDto ds1 = new DownstreamRunDto(
                "platform/common-deploy", "common-deploy", 101, "/job/platform/101/",
                "FAILED", 4000L, false,
                List.of(stage("Helm Upgrade", "FAILED", "Timeout connecting to https://k8s.corp:6443 pod 1234")));
        DownstreamRunDto ds2 = new DownstreamRunDto(
                "platform/common-deploy", "common-deploy", 102, "/job/platform/102/",
                "FAILED", 4200L, false,
                List.of(stage("Helm Upgrade", "FAILED", "Timeout connecting to https://k8s.corp:6443 pod 5678")));
        DownstreamRunDto restrictedDs = new DownstreamRunDto(
                null, "Restricted", 0, null, "FAILED", 0L, true,
                List.of(stage("Helm Upgrade", "FAILED", "Timeout connecting to https://k8s.corp:6443 pod 9999")));

        RunGraphDto app1 = runWithStages("billing-api", "FAILED", List.of(
                new StageNodeDto("1", "Deploy", "FAILED", 5000L, "rocket", null, List.of(ds1), 0)));
        RunGraphDto app2 = runWithStages("orders-api", "FAILED", List.of(
                new StageNodeDto("1", "Deploy", "FAILED", 5000L, "rocket", null, List.of(ds2), 0)));
        RunGraphDto app3 = runWithStages("secret-api", "FAILED", List.of(
                new StageNodeDto("1", "Deploy", "FAILED", 5000L, "rocket", null, List.of(restrictedDs), 0)));

        List<FailureClusterDto> clusters = FailureClusterDetector.detect(List.of(app1, app2, app3));
        assertEquals(1, clusters.size());
        FailureClusterDto c = clusters.get(0);
        assertEquals("common-deploy / Helm Upgrade", c.getStageName());
        assertEquals(2, c.getCount());
        assertEquals(List.of("billing-api", "orders-api"), c.getApps());
    }

    private static RunGraphDto runWithStages(String app, String status, List<StageNodeDto> stages) {
        return new RunGraphDto(
                "FP-1/" + app + "#1", "FP-1", app, "AC/FP-1/" + app,
                "/job/AC/job/FP-1/job/" + app + "/", 1,
                "/job/AC/job/FP-1/job/" + app + "/1/", status, false,
                1000L, 100L, null, 0, stages);
    }

    private static StageNodeDto stage(String name, String status, String errorSummary) {
        return new StageNodeDto(
                "1", name, status, 50L, "default", errorSummary,
                Collections.emptyList(), Collections.emptyList(), 0);
    }
}
