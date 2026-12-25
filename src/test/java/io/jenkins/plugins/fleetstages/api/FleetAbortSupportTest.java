package io.jenkins.plugins.fleetstages.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import hudson.model.Item;
import hudson.model.Result;
import hudson.model.User;
import hudson.security.ACL;
import hudson.security.ACLContext;
import java.util.concurrent.TimeUnit;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for {@link FleetAbortSupport} cascading abort and {@link Item#CANCEL} RBAC.
 */
public class FleetAbortSupportTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 180;
    }

    @Test
    public void cascadeAbortStopsFireAndForgetChildWhenAuthorized() throws Exception {
        WorkflowJob child = j.createProject(WorkflowJob.class, "child-ok");
        child.setDefinition(new CpsFlowDefinition(
                "node { sleep time: 120, unit: 'SECONDS' }", true));

        WorkflowJob parent = j.createProject(WorkflowJob.class, "parent-ok");
        parent.setDefinition(new CpsFlowDefinition(
                "build job: 'child-ok', wait: false\n"
                        + "sleep time: 120, unit: 'SECONDS'\n",
                true));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice");
        auth.grant(Item.READ, Item.CANCEL).onItems(parent, child).to("alice");
        j.jenkins.setAuthorizationStrategy(auth);

        WorkflowRun parentRun = parent.scheduleBuild2(0).waitForStart();
        WorkflowRun childRun = awaitFirstBuild(child, 30);

        FleetAbortSupport.AbortResult result;
        try (ACLContext ignored = ACL.as(User.getById("alice", true))) {
            result = FleetAbortSupport.abortCascade(j.jenkins, parentRun);
        }

        assertEquals(2, result.stoppedCount);
        assertEquals(0, result.skippedCount);
        JSONObject json = FleetAbortSupport.toJson(result);
        assertTrue(json.getBoolean("ok"));
        assertEquals(2, json.getInt("stoppedCount"));

        j.waitForCompletion(parentRun);
        j.waitForCompletion(childRun);
        assertEquals(Result.ABORTED, parentRun.getResult());
        assertEquals(Result.ABORTED, childRun.getResult());
    }

    @Test
    public void cascadeAbortSkipsChildWithoutCancelPermission() throws Exception {
        WorkflowJob child = j.createProject(WorkflowJob.class, "child-denied");
        child.setDefinition(new CpsFlowDefinition(
                "node { sleep time: 120, unit: 'SECONDS' }", true));

        WorkflowJob parent = j.createProject(WorkflowJob.class, "parent-partial");
        parent.setDefinition(new CpsFlowDefinition(
                "build job: 'child-denied', wait: false\n"
                        + "sleep time: 120, unit: 'SECONDS'\n",
                true));

        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("bob");
        auth.grant(Item.READ, Item.CANCEL).onItems(parent).to("bob");
        auth.grant(Item.READ).onItems(child).to("bob");
        j.jenkins.setAuthorizationStrategy(auth);

        WorkflowRun parentRun = parent.scheduleBuild2(0).waitForStart();
        WorkflowRun childRun = awaitFirstBuild(child, 30);

        FleetAbortSupport.AbortResult result;
        try (ACLContext ignored = ACL.as(User.getById("bob", true))) {
            result = FleetAbortSupport.abortCascade(j.jenkins, parentRun);
        }

        try {
            assertEquals(1, result.stoppedCount);
            assertEquals(1, result.skippedCount);
            j.waitForCompletion(parentRun);
            assertEquals(Result.ABORTED, parentRun.getResult());
            assertTrue("Child without Item.CANCEL must keep running", childRun.isBuilding());
        } finally {
            if (childRun.isBuilding()) {
                childRun.doKill();
            }
        }
    }

    private WorkflowRun awaitFirstBuild(WorkflowJob job, int timeoutSeconds) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            WorkflowRun run = job.getLastBuild();
            if (run != null && run.isBuilding()) {
                return run;
            }
            Thread.sleep(100L);
        }
        throw new AssertionError("Timed out waiting for child build to start: " + job.getFullName());
    }
}
