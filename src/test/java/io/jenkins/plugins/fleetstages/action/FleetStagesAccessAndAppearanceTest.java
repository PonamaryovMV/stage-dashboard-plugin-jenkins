package io.jenkins.plugins.fleetstages.action;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Item;
import hudson.model.User;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.config.ArgoClusterConfig;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.config.FleetStagesUserProperty;
import io.jenkins.plugins.fleetstages.config.IconMappingRule;
import java.net.URL;
import java.util.List;
import jenkins.model.Jenkins;
import org.htmlunit.Page;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for FR-21 ({@link FleetStagesUserProperty} per-user appearance toggle)
 * and FR-24 ({@link FleetStagesConfiguration#hasDashboardAccess()} group/user allowlist).
 */
public class FleetStagesAccessAndAppearanceTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void userAppearancePropertyAndGlobalGroupAccessAreEnforced() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");
        WorkflowJob job = fp1.createProject(WorkflowJob.class, "payments-api");
        job.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'ok' }", true));
        j.assertBuildStatusSuccess(job.scheduleBuild2(0));

        JenkinsRule.DummySecurityRealm realm = j.createDummySecurityRealm();
        realm.addGroups("alice", "devops");
        realm.addGroups("dave", "devops");
        j.jenkins.setSecurityRealm(realm);

        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice", "charlie", "dave");
        auth.grant(Item.READ).onFolders(ac).to("alice", "charlie", "dave");
        j.jenkins.setAuthorizationStrategy(auth);

        User alice = User.getById("alice", true);
        User charlie = User.getById("charlie", true);
        User dave = User.getById("dave", true);

        // FR-21: Descriptor is enabled and toggles FleetStagesJobAction per user
        FleetStagesUserProperty.DescriptorImpl propDesc =
                (FleetStagesUserProperty.DescriptorImpl) j.jenkins.getDescriptorOrDie(FleetStagesUserProperty.class);
        assertTrue(propDesc.isEnabled());

        FleetStagesJobAction jobAction = new FleetStagesJobAction(job);
        FleetStagesFolderAction folderAction = new FleetStagesFolderAction(ac);

        try (ACLContext ignored = ACL.as(alice)) {
            assertTrue(FleetStagesUserProperty.isEnabledForCurrentUser());
            assertEquals(FleetStagesRootAction.ICON_NAME, jobAction.getIconFileName());
        }

        alice.addProperty(new FleetStagesUserProperty(false));
        try (ACLContext ignored = ACL.as(alice)) {
            assertFalse(FleetStagesUserProperty.isEnabledForCurrentUser());
            assertNull(jobAction.getIconFileName());
        }
        try (ACLContext ignored = ACL.as(dave)) {
            assertTrue(FleetStagesUserProperty.isEnabledForCurrentUser());
            assertEquals(FleetStagesRootAction.ICON_NAME, jobAction.getIconFileName());
        }

        alice.addProperty(new FleetStagesUserProperty(true));
        try (ACLContext ignored = ACL.as(alice)) {
            assertTrue(FleetStagesUserProperty.isEnabledForCurrentUser());
            assertEquals(FleetStagesRootAction.ICON_NAME, jobAction.getIconFileName());
        }

        // FR-24: Restrict dashboard & REST API access to "devops" group only
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        assertNotNull(cfg);
        cfg.setAllowAllAuthenticated(false);
        cfg.setAllowedGroups("devops");

        try (ACLContext ignored = ACL.as(alice)) {
            assertTrue(cfg.hasDashboardAccess());
            assertEquals(FleetStagesRootAction.ICON_NAME, jobAction.getIconFileName());
            assertEquals(FleetStagesRootAction.ICON_NAME, folderAction.getIconFileName());
        }
        try (ACLContext ignored = ACL.as(charlie)) {
            assertFalse(cfg.hasDashboardAccess());
            assertNull(jobAction.getIconFileName());
            assertNull(folderAction.getIconFileName());
        }

        // End-to-end HTTP checks: alice (in devops + Item.READ) gets 200; charlie (Item.READ, not in devops) gets 403
        JenkinsRule.WebClient aliceWc = newClient();
        aliceWc.login("alice", "alice");
        Page aliceRuns = aliceWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        assertEquals(200, aliceRuns.getWebResponse().getStatusCode());
        assertTrue(aliceRuns.getWebResponse().getContentAsString().contains("payments-api"));

        JenkinsRule.WebClient charlieWc = newClient();
        charlieWc.login("charlie", "charlie");
        Page charlieRuns = charlieWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        assertEquals(403, charlieRuns.getWebResponse().getStatusCode());

        Page charlieJobRuns = charlieWc.getPage(
                new URL(j.getURL(), "job/AC/job/FP-1/job/payments-api/fleet-stages/api/runs"));
        assertEquals(403, charlieJobRuns.getWebResponse().getStatusCode());
    }

    @Test
    public void globalConfigurationRoundtripPreservesFields() throws Exception {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        assertNotNull(cfg);
        cfg.setMaxRunsPerFolder(150);
        cfg.setEnableJobPageView(false);
        cfg.setEnableRunPageView(false);
        cfg.setEnableFailureClustering(false);
        cfg.setAllowAllAuthenticated(false);
        cfg.setAllowedGroups("qa-team,devops");
        cfg.setArgoClusters(List.of(new ArgoClusterConfig("prod-cluster", "https://argo.example.com", "argo-cred", true)));
        cfg.setIconRules(List.of(new IconMappingRule(IconMappingRule.MATCH_CONTAINS, "smoke", "security", "verify")));
        cfg.save();

        j.configRoundtrip();

        FleetStagesConfiguration reloaded = FleetStagesConfiguration.get();
        assertEquals(150, reloaded.getMaxRunsPerFolder());
        assertFalse(reloaded.isEnableJobPageView());
        assertFalse(reloaded.isEnableRunPageView());
        assertFalse(reloaded.isEnableFailureClustering());
        assertFalse(reloaded.isAllowAllAuthenticated());
        assertEquals("qa-team,devops", reloaded.getAllowedGroups());
        assertEquals(1, reloaded.getArgoClusters().size());
        assertEquals("prod-cluster", reloaded.getArgoClusters().get(0).getClusterName());
        assertTrue(reloaded.getArgoClusters().get(0).isIgnoreTls());
        assertFalse(reloaded.getIconRules().isEmpty());
        assertEquals("verify", reloaded.getIconRules().get(0).getIconKey());
    }

    private JenkinsRule.WebClient newClient() {
        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);
        wc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        return wc;
    }
}
