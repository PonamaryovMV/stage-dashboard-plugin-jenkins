package io.jenkins.plugins.fleetstages.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Item;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.service.FleetI18nService;
import java.net.URL;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.htmlunit.HttpMethod;
import org.htmlunit.Page;
import org.htmlunit.WebRequest;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Integration tests for FR-14 ({@link FleetI18nService} + {@code i18n} JSON)
 * and FR-27 ({@link FleetEventBus} + {@code GET api/events} RBAC).
 */
public class FleetSseAndI18nTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    {
        j.timeout = 300;
    }

    @Test
    public void i18nBundlesEventBusAndEventsEndpointRbacWork() throws Exception {
        // FR-14: distinct localized bundles for English and Russian
        Map<String, String> en = FleetI18nService.messagesFor(Locale.ENGLISH);
        Map<String, String> ru = FleetI18nService.messagesFor(Locale.forLanguageTag("ru"));
        assertFalse(en.isEmpty());
        assertFalse(ru.isEmpty());
        assertEquals("All", en.get("status.all"));
        assertEquals("Pause", en.get("btn.pause"));
        assertEquals("Compact", en.get("btn.compact"));
        assertEquals("Все", ru.get("status.all"));
        assertEquals("Пауза", ru.get("btn.pause"));
        assertEquals("Компактно", ru.get("btn.compact"));
        assertNotEquals(en.get("status.all"), ru.get("status.all"));

        // FR-27: FleetEventBus delivers published scope events and cleans up on unsubscribe
        FleetEventBus bus = FleetEventBus.get();
        int baselineSubs = bus.subscriberCount();
        FleetEventBus.Subscription sub = bus.subscribe();
        assertEquals(baselineSubs + 1, bus.subscriberCount());
        bus.publish("AC/FP-1/payments-api");
        assertEquals("AC/FP-1/payments-api", sub.poll(2, TimeUnit.SECONDS));
        bus.unsubscribe(sub);
        assertEquals(baselineSubs, bus.subscriberCount());

        // Setup folder/job + RBAC
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp1 = ac.createProject(Folder.class, "FP-1");
        WorkflowJob job = fp1.createProject(WorkflowJob.class, "payments-api");
        job.setDefinition(new CpsFlowDefinition("stage('Build') { echo 'ok' }", true));
        j.assertBuildStatusSuccess(job.scheduleBuild2(0));

        JenkinsRule.DummySecurityRealm realm = j.createDummySecurityRealm();
        realm.addGroups("alice", "devops");
        j.jenkins.setSecurityRealm(realm);

        MockAuthorizationStrategy auth = new MockAuthorizationStrategy();
        auth.grant(Jenkins.READ).everywhere().to("alice", "charlie");
        auth.grant(Item.READ).onFolders(ac).to("alice", "charlie");
        j.jenkins.setAuthorizationStrategy(auth);

        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        cfg.setAllowAllAuthenticated(false);
        cfg.setAllowedGroups("devops");

        // GET api/runs includes localized i18n dictionary matching Accept-Language
        JenkinsRule.WebClient aliceWc = newClient();
        aliceWc.login("alice", "alice");
        WebRequest ruReq = new WebRequest(new URL(j.getURL(), "job/AC/fleet-stages/api/runs"), HttpMethod.GET);
        ruReq.setAdditionalHeader("Accept-Language", "ru");
        Page runsPage = aliceWc.getPage(ruReq);
        assertEquals(200, runsPage.getWebResponse().getStatusCode());
        JSONObject root = JSONObject.fromObject(runsPage.getWebResponse().getContentAsString());
        assertTrue(root.has("rev"));
        long rev = root.getLong("rev");
        assertTrue(rev > 0L);
        assertTrue(root.has("i18n"));
        JSONObject i18n = root.getJSONObject("i18n");
        assertEquals("Все", i18n.getString("status.all"));
        assertEquals("ТВ-режим", i18n.getString("btn.tvMode"));

        // sinceRev matching current revision returns 304 Not Modified immediately
        Page notModified = aliceWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs?sinceRev=" + rev));
        assertEquals(304, notModified.getWebResponse().getStatusCode());

        // includeI18n=false omits i18n map on subsequent polls
        Page noI18nPage = aliceWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/runs?includeI18n=false"));
        assertEquals(200, noI18nPage.getWebResponse().getStatusCode());
        JSONObject noI18nRoot = JSONObject.fromObject(noI18nPage.getWebResponse().getContentAsString());
        assertTrue(noI18nRoot.getJSONObject("i18n").isEmpty());

        // GET api/events enforces hasDashboardAccess() -> 403 for charlie
        JenkinsRule.WebClient charlieWc = newClient();
        charlieWc.login("charlie", "charlie");
        Page charlieEvents = charlieWc.getPage(new URL(j.getURL(), "job/AC/fleet-stages/api/events"));
        assertEquals(403, charlieEvents.getWebResponse().getStatusCode());
    }

    private JenkinsRule.WebClient newClient() {
        JenkinsRule.WebClient wc = j.createWebClient();
        wc.getOptions().setJavaScriptEnabled(false);
        wc.getOptions().setCssEnabled(false);
        wc.getOptions().setThrowExceptionOnFailingStatusCode(false);
        return wc;
    }
}
