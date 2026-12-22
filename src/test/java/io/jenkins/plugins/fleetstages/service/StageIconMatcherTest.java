package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.jenkins.plugins.fleetstages.config.IconMappingRule;
import java.util.List;
import org.junit.Test;

/**
 * Unit tests for {@link StageIconMatcher} covering the 61-icon catalog,
 * hub classification, {@link IconMappingRule} overrides (CONTAINS, EXACT, REGEX),
 * case-insensitivity, and fallbacks.
 */
public class StageIconMatcherTest {

    @Test
    public void nullAndBlankReturnDefault() {
        assertEquals("default", StageIconMatcher.matchIcon(null, false));
        assertEquals("default", StageIconMatcher.matchIcon("", false));
        assertEquals("default", StageIconMatcher.matchIcon("   \t\n ", false));
        assertEquals("default", StageIconMatcher.matchIcon(null, true));
        assertEquals("default", StageIconMatcher.matchIcon("", true));
        assertEquals("default", StageIconMatcher.matchIcon("  ", true));
    }

    @Test
    public void matchesAllBuiltInCategoriesAndNewIcons() {
        assertEquals("git", StageIconMatcher.matchIcon("Checkout", false));
        assertEquals("bitbucket", StageIconMatcher.matchIcon("Bitbucket Clone", false));
        assertEquals("gitlab", StageIconMatcher.matchIcon("GitLab Sync", false));
        assertEquals("github", StageIconMatcher.matchIcon("GitHub PR", false));

        assertEquals("helm", StageIconMatcher.matchIcon("HELM", false));
        assertEquals("helm", StageIconMatcher.matchIcon("Chart Package", false));
        assertEquals("kubernetes", StageIconMatcher.matchIcon("k8s manifest", false));
        assertEquals("argo", StageIconMatcher.matchIcon("Argo Deploy", false));
        assertEquals("openshift", StageIconMatcher.matchIcon("OpenShift Rollout", false));
        assertEquals("deploy", StageIconMatcher.matchIcon("Deploy Prod", false));

        assertEquals("docker", StageIconMatcher.matchIcon("Docker Image", false));
        assertEquals("docker", StageIconMatcher.matchIcon("Kaniko Push Registry", false));
        assertEquals("build", StageIconMatcher.matchIcon("Build", false));
        assertEquals("maven", StageIconMatcher.matchIcon("Maven Compile", false));
        assertEquals("gradle", StageIconMatcher.matchIcon("Gradle Assemble", false));
        assertEquals("npm", StageIconMatcher.matchIcon("NPM Install", false));
        assertEquals("python", StageIconMatcher.matchIcon("Python Pytest", false));
        assertEquals("go", StageIconMatcher.matchIcon("Golang Build", false));
        assertEquals("java", StageIconMatcher.matchIcon("Java 17", false));

        assertEquals("db", StageIconMatcher.matchIcon("Flyway Migrate", false));
        assertEquals("nexus", StageIconMatcher.matchIcon("Publish Nexus", false));
        assertEquals("artifactory", StageIconMatcher.matchIcon("Upload Artifactory", false));
        assertEquals("harbor", StageIconMatcher.matchIcon("Harbor Scan", false));
        assertEquals("artifact", StageIconMatcher.matchIcon("Publish Archive", false));

        assertEquals("vault", StageIconMatcher.matchIcon("Vault Secrets", false));
        assertEquals("terraform", StageIconMatcher.matchIcon("Terraform Plan", false));
        assertEquals("ansible", StageIconMatcher.matchIcon("Ansible Provision", false));

        assertEquals("sast", StageIconMatcher.matchIcon("SAST", false));
        assertEquals("dast", StageIconMatcher.matchIcon("DAST", false));
        assertEquals("verify", StageIconMatcher.matchIcon("Verify limits", false));
        assertEquals("verify", StageIconMatcher.matchIcon("Lint Check", false));
        assertEquals("sonar", StageIconMatcher.matchIcon("SonarQube", false));
        assertEquals("trivy", StageIconMatcher.matchIcon("Trivy Image", false));
        assertEquals("qualitygate", StageIconMatcher.matchIcon("Quality Gate", false));
        assertEquals("qualitygate", StageIconMatcher.matchIcon("QG Check", false));
        assertEquals("shield", StageIconMatcher.matchIcon("Security Scan", false));

        assertEquals("unittest", StageIconMatcher.matchIcon("UnitTest", false));
        assertEquals("test", StageIconMatcher.matchIcon("Test Suite", false));
        assertEquals("playwright", StageIconMatcher.matchIcon("Playwright E2E", false));
        assertEquals("cypress", StageIconMatcher.matchIcon("Cypress UI", false));
        assertEquals("selenium", StageIconMatcher.matchIcon("Selenium Grid", false));

        assertEquals("slack", StageIconMatcher.matchIcon("Notify Slack", false));
        assertEquals("telegram", StageIconMatcher.matchIcon("Telegram Alert", false));
        assertEquals("notify", StageIconMatcher.matchIcon("Email Alert", false));
        assertEquals("approve", StageIconMatcher.matchIcon("Manual Approval", false));
        assertEquals("jmeter", StageIconMatcher.matchIcon("JMeter Stress", false));
        assertEquals("perf", StageIconMatcher.matchIcon("K6 Load", false));
        assertEquals("cleanup", StageIconMatcher.matchIcon("Cleanup Workspace", false));

        assertEquals("opentelemetry", StageIconMatcher.matchIcon("OpenTelemetry Trace", false));
        assertEquals("apihub", StageIconMatcher.matchIcon("API Hub Sync", false));
        assertEquals("cmdb", StageIconMatcher.matchIcon("CMDB Register", false));
        assertEquals("config", StageIconMatcher.matchIcon("Config Validate", false));
        assertEquals("json", StageIconMatcher.matchIcon("JSON Schema", false));

        assertEquals("default", StageIconMatcher.matchIcon("getFpData", false));
        assertEquals("default", StageIconMatcher.matchIcon("Prepare Metadata", false));
    }

    @Test
    public void matchesDownstreamHubCategories() {
        assertEquals("sca", StageIconMatcher.matchIcon("SCA", true));
        assertEquals("sca", StageIconMatcher.matchIcon("Security Scan", true));
        assertEquals("argo", StageIconMatcher.matchIcon("Argo Deploy", true));
        assertEquals("deploy", StageIconMatcher.matchIcon("Deploy Prod", true));
        assertEquals("default", StageIconMatcher.matchIcon("Trigger Child", true));
        assertEquals("default", StageIconMatcher.matchIcon("Post Action", true));
    }

    @Test
    public void customIconMappingRulesOverrideBuiltInsAndIgnoreInvalidRegex() {
        List<IconMappingRule> rules = List.of(
                new IconMappingRule(IconMappingRule.MATCH_REGEX, "[invalid-regex(", "sec", "vault"),
                new IconMappingRule(IconMappingRule.MATCH_CONTAINS, "smoke-check", "sec", "perf"),
                new IconMappingRule(IconMappingRule.MATCH_EXACT, "custom-sec", "sec", "vault"),
                new IconMappingRule(IconMappingRule.MATCH_REGEX, "^my-app-.*$", "infra", "json"));

        assertEquals("perf", StageIconMatcher.matchIcon("Smoke-Check Prod", false, rules));
        assertEquals("vault", StageIconMatcher.matchIcon("custom-sec", true, rules));
        assertEquals("default", StageIconMatcher.matchIcon("unmatched-step-extra", false, rules));
        assertEquals("json", StageIconMatcher.matchIcon("my-app-schema", false, rules));

        // Unmatched stages still fall through to hubs and built-in rules
        assertEquals("sca", StageIconMatcher.matchIcon("SCA", true, rules));
        assertEquals("sast", StageIconMatcher.matchIcon("SAST", false, rules));
        assertEquals("default", StageIconMatcher.matchIcon("OtherStep", false, rules));
        assertFalse(StageIconMatcher.defaultIconRules().isEmpty());
    }

    @Test
    public void configuredDownstreamHubHandlesCustomAndInvalidRegexFallback() {
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub(null, ".*"));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("   ", ".*"));

        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("SCA (2)", null));
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("Argo Deploy", ""));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("UnitTest", "   "));

        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("Trigger Downstream", "(?i).*downstream.*"));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("SCA", "(?i).*downstream.*"));

        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("SCA", "[unclosed("));
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("Argo Deploy", "*invalid?("));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("Checkout", "[unclosed("));
    }
}
