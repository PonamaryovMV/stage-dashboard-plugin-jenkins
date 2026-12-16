package io.jenkins.plugins.fleetstages.service;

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
import io.jenkins.plugins.fleetstages.model.DownstreamRunDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import io.jenkins.plugins.fleetstages.model.UpstreamRunDto;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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
 * Integration tests for {@link DownstreamStageAssembler} covering downstream {@code build job}
 * attachment via {@code DownstreamBuildAction}, depth clamping, and {@code restricted: true} RBAC.
 */
public class DownstreamStageAssemblerTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void attachesDownstreamBuildToEnclosingStageAndMasksRestrictedChild() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");

        WorkflowJob scaScanner = j.createProject(WorkflowJob.class, "sca-scanner");
        scaScanner.setDefinition(new CpsFlowDefinition(
                "currentBuild.displayName = '#1 release-2.5'\n"
                        + "stage('Sonar Scan') { echo 'scanning' }\n"
                        + "stage('Quality Gate') { echo 'passed' }\n",
                true));

        WorkflowJob app = fp1.createProject(WorkflowJob.class, "app");
        app.setDefinition(new CpsFlowDefinition(
                "stage('Checkout') { echo 'ok' }\n"
                        + "stage('SCA') {\n"
                        + "  parallel(\n"
                        + "    api: { build job: 'sca-scanner' }\n"
                        + "  )\n"
                        + "}\n"
                        + "stage('UnitTest') { echo 'unit ok' }\n",
                true));

        WorkflowRun appRun = j.assertBuildStatusSuccess(app.scheduleBuild2(0));

        // 1. Full assembly as system/admin attaches sca-scanner #1 under SCA
        RunGraphDto fullGraph = DownstreamStageAssembler.assembleRunGraph(appRun, "AC", 2);
        assertNotNull(fullGraph);
        assertEquals(
                List.of("Checkout", "SCA", "UnitTest"),
                fullGraph.getStages().stream().map(StageNodeDto::getName).collect(Collectors.toList()));

        Map<String, StageNodeDto> byName = fullGraph.getStages().stream()
                .collect(Collectors.toMap(StageNodeDto::getName, s -> s));
        StageNodeDto sca = byName.get("SCA");
        assertEquals("sca", sca.getIconHint());
        assertTrue("Consumed parallel wrapper around downstream build should be stripped",
                sca.getParallelBranches().isEmpty());
        assertEquals(1, sca.getDownstream().size());

        DownstreamRunDto child = sca.getDownstream().get(0);
        assertEquals("sca-scanner", child.getJobFullName());
        assertEquals(1, child.getBuildNumber());
        assertEquals("#1 release-2.5", child.getBuildDisplayName());
        assertFalse(child.isRestricted());
        assertEquals("SUCCESS", child.getStatus());
        assertEquals(
                List.of("Sonar Scan", "Quality Gate"),
                child.getStages().stream().map(StageNodeDto::getName).collect(Collectors.toList()));

        // maxDepth=0 skips downstream attachment
        RunGraphDto shallowGraph = DownstreamStageAssembler.assembleRunGraph(appRun, "AC", 0);
        StageNodeDto shallowSca = shallowGraph.getStages().stream()
                .filter(s -> "SCA".equals(s.getName()))
                .findFirst()
                .orElseThrow();
        assertTrue(shallowSca.getDownstream().isEmpty());

        // 2. RBAC: alice has READ on AC + sca-scanner; bob has READ on AC only (NO READ on sca-scanner)
        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice", "bob");
        auth.grant(Item.READ).onFolders(ac).to("alice", "bob");
        auth.grant(Item.READ).onItems(scaScanner).to("alice");
        j.jenkins.setAuthorizationStrategy(auth);

        try (ACLContext ignored = ACL.as(User.getById("bob", true))) {
            assertTrue(app.hasPermission(Item.READ));
            assertFalse(scaScanner.hasPermission(Item.READ));

            RunGraphDto bobGraph = DownstreamStageAssembler.assembleRunGraph(appRun, "AC", 2);
            StageNodeDto bobSca = bobGraph.getStages().stream()
                    .filter(s -> "SCA".equals(s.getName()))
                    .findFirst()
                    .orElseThrow();
            assertEquals(1, bobSca.getDownstream().size());
            DownstreamRunDto restrictedChild = bobSca.getDownstream().get(0);
            assertTrue(restrictedChild.isRestricted());
            assertNull(restrictedChild.getJobFullName());
            assertNull(restrictedChild.getBuildDisplayName());
            assertEquals("Restricted", restrictedChild.getDisplayName());
            assertTrue(restrictedChild.getStages().isEmpty());
        }

        // 3. End-to-end HTTP check: alice sees child stages, bob sees restricted: true without leaks
        JenkinsRule.WebClient aliceWc = j.createWebClient();
        aliceWc.getOptions().setJavaScriptEnabled(false);
        aliceWc.getOptions().setCssEnabled(false);
        aliceWc.login("alice", "alice");
        Page alicePage = aliceWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        assertEquals(200, alicePage.getWebResponse().getStatusCode());
        String aliceJsonText = alicePage.getWebResponse().getContentAsString();
        assertTrue(aliceJsonText.contains("Sonar Scan"));

        JenkinsRule.WebClient bobWc = j.createWebClient();
        bobWc.getOptions().setJavaScriptEnabled(false);
        bobWc.getOptions().setCssEnabled(false);
        bobWc.login("bob", "bob");
        Page bobPage = bobWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"));
        assertEquals(200, bobPage.getWebResponse().getStatusCode());
        String bobBody = bobPage.getWebResponse().getContentAsString();
        assertFalse(bobBody.contains("sca-scanner"));
        assertFalse(bobBody.contains("Sonar Scan"));

        JSONObject bobRoot = JSONObject.fromObject(bobBody);
        JSONArray bobStages = bobRoot.getJSONArray("runs").getJSONObject(0).getJSONArray("stages");
        JSONObject bobScaJson = bobStages.getJSONObject(1);
        assertEquals("SCA", bobScaJson.getString("name"));
        JSONArray bobDownstream = bobScaJson.getJSONArray("downstream");
        assertEquals(1, bobDownstream.size());
        assertTrue(bobDownstream.getJSONObject(0).getBoolean("restricted"));
        assertTrue(bobDownstream.getJSONObject(0).getJSONArray("stages").isEmpty());
    }

    @Test
    public void resolvesUpstreamChainWithDepthLimitAndMasksRestrictedUpstream() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC-Up");
        WorkflowJob child = ac.createProject(WorkflowJob.class, "child-svc");
        child.setDefinition(new CpsFlowDefinition("stage('Deploy') { echo 'deployed' }", true));

        WorkflowJob parent = ac.createProject(WorkflowJob.class, "parent-orch");
        parent.setDefinition(new CpsFlowDefinition(
                "stage('TriggerChild') { build job: 'child-svc' }", true));

        WorkflowJob grandparent = j.createProject(WorkflowJob.class, "secret-grandparent");
        grandparent.setDefinition(new CpsFlowDefinition(
                "stage('Start') { build job: 'AC-Up/parent-orch' }", true));

        j.assertBuildStatusSuccess(grandparent.scheduleBuild2(0));
        WorkflowRun childRun = child.getLastBuild();
        assertNotNull(childRun);

        // Full depth=2 sees [secret-grandparent, parent-orch] oldest-first
        RunGraphDto depth2 = DownstreamStageAssembler.assembleRunGraph(childRun, "AC-Up", 2, 2);
        assertEquals(2, depth2.getUpstream().size());
        assertEquals(0, depth2.getUpstreamOverflowCount());
        assertEquals("secret-grandparent", depth2.getUpstream().get(0).getJobFullName());
        assertEquals("AC-Up/parent-orch", depth2.getUpstream().get(1).getJobFullName());
        assertEquals("SUCCESS", depth2.getUpstream().get(1).getStatus());

        // Depth=1 shows only immediate parent and records overflowCount=1
        RunGraphDto depth1 = DownstreamStageAssembler.assembleRunGraph(childRun, "AC-Up", 2, 1);
        assertEquals(1, depth1.getUpstream().size());
        assertEquals(1, depth1.getUpstreamOverflowCount());
        assertEquals("AC-Up/parent-orch", depth1.getUpstream().get(0).getJobFullName());

        // RBAC: reader can READ parent + child, but NOT secret-grandparent
        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("reader");
        auth.grant(Item.READ).onItems(ac, child, parent).to("reader");
        j.jenkins.setAuthorizationStrategy(auth);

        try (ACLContext ignored = ACL.as(User.getById("reader", true))) {
            RunGraphDto rbacGraph = DownstreamStageAssembler.assembleRunGraph(childRun, "AC-Up", 2, 2);
            assertEquals(2, rbacGraph.getUpstream().size());
            UpstreamRunDto maskedGrand = rbacGraph.getUpstream().get(0);
            assertTrue(maskedGrand.isRestricted());
            assertNull(maskedGrand.getJobFullName());
            assertEquals("Restricted", maskedGrand.getDisplayName());
            assertFalse(rbacGraph.getUpstream().get(1).isRestricted());
            assertFalse(rbacGraph.toJson().toString().contains("secret-grandparent"));
        }
    }
}
