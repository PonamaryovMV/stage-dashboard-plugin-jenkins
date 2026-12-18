package io.jenkins.plugins.fleetstages.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Executor;
import hudson.model.Item;
import hudson.model.Result;
import hudson.model.User;
import hudson.security.ACL;
import hudson.security.ACLContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for {@link FleetRunIndex} and {@link FleetRunListener}.
 */
public class FleetRunIndexTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    @Test
    public void ringBufferEvictsOldestAtMaxCapacity() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Ring");
        Folder fp1 = ac.createProject(Folder.class, "FP1");
        WorkflowJob app = fp1.createProject(WorkflowJob.class, "payments-api");
        app.setDefinition(new CpsFlowDefinition("echo 'ok'", true));

        FleetRunIndex bounded = new FleetRunIndex(3);
        for (int i = 1; i <= 5; i++) {
            WorkflowRun run = j.assertBuildStatusSuccess(app.scheduleBuild2(0));
            bounded.onRunCompleted(run);
        }

        List<RunRef> recent = bounded.getRecentRuns(ac, null, null, null, 10);
        assertEquals(3, recent.size());
        assertEquals(List.of(5, 4, 3), recent.stream().map(RunRef::getBuildNumber).collect(Collectors.toList()));
    }

    @Test
    public void listenerUpdatesOnStartCompletionDeletionAndSortsRunningFirst() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Live");
        Folder fp1 = ac.createProject(Folder.class, "FP1");
        WorkflowJob slowJob = fp1.createProject(WorkflowJob.class, "slow-app");
        slowJob.setDefinition(new CpsFlowDefinition("stage('Wait') { sleep time: 60, unit: 'SECONDS' }", true));

        WorkflowJob fastJob = fp1.createProject(WorkflowJob.class, "fast-app");
        fastJob.setDefinition(new CpsFlowDefinition("stage('Fast') { echo 'done' }", true));

        // Start slowJob first so its startTimeMillis is earlier than fastJob
        WorkflowRun slowRun = slowJob.scheduleBuild2(0).waitForStart();
        j.waitForMessage("Sleeping", slowRun);

        // Run fastJob to completion after slowJob started
        WorkflowRun fastRun = j.assertBuildStatusSuccess(fastJob.scheduleBuild2(0));

        List<RunRef> runs = FleetRunIndex.get().getRecentRuns(ac, null, null, null, 10);
        assertTrue(runs.size() >= 2);
        // Running build must be pinned above completed build even with earlier startTimeMillis
        assertEquals("slow-app", runs.get(0).getAppName());
        assertTrue(runs.get(0).isBuilding());
        assertEquals("RUNNING", runs.get(0).getStatus());

        assertEquals("fast-app", runs.get(1).getAppName());
        assertFalse(runs.get(1).isBuilding());
        assertEquals("SUCCESS", runs.get(1).getStatus());

        // Interrupt slowRun -> FleetRunListener#onCompleted updates status to ABORTED
        Executor exec = slowRun.getExecutor();
        if (exec != null) {
            exec.interrupt(Result.ABORTED);
        } else if (slowRun.getExecution() != null) {
            slowRun.getExecution().interrupt(Result.ABORTED);
        }
        j.waitForCompletion(slowRun);

        List<RunRef> afterComplete = FleetRunIndex.get().getRecentRuns(ac, null, null, null, 10);
        // Now fastRun (started later) should sort ahead of slowRun (started earlier)
        assertEquals("fast-app", afterComplete.get(0).getAppName());
        assertEquals("slow-app", afterComplete.get(1).getAppName());
        assertFalse(afterComplete.get(1).isBuilding());
        assertEquals("ABORTED", afterComplete.get(1).getStatus());

        // Deleting fastRun removes it via FleetRunListener#onDeleted
        fastRun.delete();
        List<RunRef> afterDelete = FleetRunIndex.get().getRecentRuns(ac, null, null, null, 10);
        assertFalse(afterDelete.stream().anyMatch(r -> "fast-app".equals(r.getAppName())));
    }

    @Test
    public void folderScopingAndFiltersWorkCorrectly() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Scope");
        Folder fp1 = ac.createProject(Folder.class, "FP1");
        Folder fp2 = ac.createProject(Folder.class, "FP2");
        Folder otherAc = j.createProject(Folder.class, "Other-AC");
        Folder fpOther = otherAc.createProject(Folder.class, "FP-Other");

        WorkflowJob app1 = fp1.createProject(WorkflowJob.class, "orders-api");
        app1.setDefinition(new CpsFlowDefinition("echo 'ok'", true));

        WorkflowJob app2 = fp2.createProject(WorkflowJob.class, "billing-worker");
        app2.setDefinition(new CpsFlowDefinition("error 'boom'", true));

        WorkflowJob app3 = fpOther.createProject(WorkflowJob.class, "external-svc");
        app3.setDefinition(new CpsFlowDefinition("echo 'other'", true));

        j.assertBuildStatusSuccess(app1.scheduleBuild2(0));
        j.assertBuildStatus(Result.FAILURE, app2.scheduleBuild2(0));
        j.assertBuildStatusSuccess(app3.scheduleBuild2(0));

        FleetRunIndex index = FleetRunIndex.get();

        // Folder scoping: AC sees FP1 + FP2, never Other-AC; FP1 sees only app1
        assertEquals(List.of("FP1", "FP2"), index.getChildFolderNames(ac));
        List<RunRef> acRuns = index.getRecentRuns(ac, null, null, null, 10);
        assertEquals(2, acRuns.size());
        assertFalse(acRuns.stream().anyMatch(r -> "external-svc".equals(r.getAppName())));

        List<RunRef> fp1Scoped = index.getRecentRuns(fp1, null, null, null, 10);
        assertEquals(1, fp1Scoped.size());
        assertEquals("orders-api", fp1Scoped.get(0).getAppName());

        // fp filter
        List<RunRef> fp2Filtered = index.getRecentRuns(ac, "FP2", null, null, 10);
        assertEquals(1, fp2Filtered.size());
        assertEquals("billing-worker", fp2Filtered.get(0).getAppName());

        // status filter
        List<RunRef> failedOnly = index.getRecentRuns(ac, "ALL", "FAILED", null, 10);
        assertEquals(1, failedOnly.size());
        assertEquals("billing-worker", failedOnly.get(0).getAppName());

        List<RunRef> successOnly = index.getRecentRuns(ac, null, "SUCCESS", null, 10);
        assertEquals(1, successOnly.size());
        assertEquals("orders-api", successOnly.get(0).getAppName());

        // q search filter (app, fp, #buildNumber)
        assertEquals(1, index.getRecentRuns(ac, null, null, "orders", 10).size());
        assertEquals(1, index.getRecentRuns(ac, null, null, "fp2", 10).size());
        assertEquals(2, index.getRecentRuns(ac, null, null, "#1", 10).size());
        assertEquals(0, index.getRecentRuns(ac, null, null, "nonexistent", 10).size());

        // latestPerJob deduplicates multiple builds of the same job
        j.assertBuildStatusSuccess(app1.scheduleBuild2(0));
        List<RunRef> allRuns = index.getRecentRuns(ac, null, null, null, 10, false);
        assertEquals(3, allRuns.size());
        List<RunRef> latestOnly = index.getRecentRuns(ac, null, null, null, 10, true);
        assertEquals(2, latestOnly.size());
        assertEquals(2, latestOnly.stream().filter(r -> "orders-api".equals(r.getAppName())).findFirst().orElseThrow().getBuildNumber());

        // latestPerJob + status filter: when latest build is SUCCESS, filtering FAILED with latestPerJob=true still finds prior FAILED build
        List<RunRef> latestFailed = index.getRecentRuns(ac, null, "FAILED", null, 10, true);
        assertEquals(1, latestFailed.size());
        assertEquals("billing-worker", latestFailed.get(0).getAppName());

        // ReDoS protection: catastrophic regex terminates safely without hanging
        QueueRunCollector.SearchMatcher redos = QueueRunCollector.compileSearch("regex:(a+)+$");
        assertFalse(redos.matches("a".repeat(35) + "!", "fp", "AC/fp/app", 1, null, "SUCCESS"));
    }

    @Test
    public void concurrentReadsWritesAndClearDoNotThrowOrDeadlock() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Race");
        Folder fp1 = ac.createProject(Folder.class, "FP1");
        WorkflowJob app = fp1.createProject(WorkflowJob.class, "race-app");
        app.setDefinition(new CpsFlowDefinition("echo 'ok'", true));
        WorkflowRun run1 = j.assertBuildStatusSuccess(app.scheduleBuild2(0));
        WorkflowRun run2 = j.assertBuildStatusSuccess(app.scheduleBuild2(0));

        FleetRunIndex concurrentIndex = new FleetRunIndex(25);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < 6; t++) {
                final int threadId = t;
                tasks.add(() -> {
                    for (int i = 0; i < 40; i++) {
                        if (threadId % 3 == 0) {
                            concurrentIndex.onRunCompleted((i % 2 == 0) ? run1 : run2);
                        } else if (threadId % 3 == 1) {
                            List<RunRef> res = concurrentIndex.getRecentRuns(ac, null, null, null, 10);
                            assertTrue(res.size() <= 10);
                        } else {
                            concurrentIndex.getRecentRuns(fp1, null, "SUCCESS", "race", 5, true);
                        }
                    }
                    return null;
                });
            }
            List<Future<Void>> futures = pool.invokeAll(tasks, 15, TimeUnit.SECONDS);
            for (Future<Void> f : futures) {
                assertFalse("Task timed out", f.isCancelled());
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void folderAvailableTagsRespectsRbacAndUpdatesOnDelete() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Tags");
        Folder visibleFp = ac.createProject(Folder.class, "FP-Visible");
        Folder secretFp = ac.createProject(Folder.class, "FP-Secret");

        WorkflowJob visibleJob = visibleFp.createProject(WorkflowJob.class, "visible-app");
        visibleJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_ENV = 'prod'\n"
                        + "env.FLEET_TAG_TEAM = 'core'\n"
                        + "echo 'ok'\n",
                true));

        WorkflowJob secretJob = secretFp.createProject(WorkflowJob.class, "secret-app");
        secretJob.setDefinition(new CpsFlowDefinition(
                "env.FLEET_TAG_ENV = 'secret'\n"
                        + "echo 'ok'\n",
                true));

        WorkflowRun visibleRun = j.assertBuildStatusSuccess(visibleJob.scheduleBuild2(0));
        j.assertBuildStatusSuccess(secretJob.scheduleBuild2(0));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice");
        auth.grant(Item.READ).onItems(ac).to("alice");
        auth.grant(Item.READ).onFolders(visibleFp).to("alice");
        j.jenkins.setAuthorizationStrategy(auth);

        try (ACLContext ignored = ACL.as(User.getById("alice", true))) {
            Set<String> tags = FleetRunIndex.get().getAvailableTags(ac);
            assertTrue(tags.contains("ENV: prod"));
            assertTrue(tags.contains("TEAM: core"));
            assertFalse(tags.contains("ENV: secret"));
        }

        visibleRun.delete();
        Set<String> afterDelete = FleetRunIndex.get().getAvailableTags(ac);
        assertFalse(afterDelete.contains("ENV: prod"));
        assertFalse(afterDelete.contains("TEAM: core"));
    }
}
