package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Unit tests for {@link StageIconMatcher} covering all 16 Icon Pack C categories,
 * hub classification, custom regex=iconKey overrides, case-insensitivity, and fallbacks.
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
    public void matchesAllSixteenBuiltInIconPackCCategories() {
        assertEquals("git", StageIconMatcher.matchIcon("Checkout", false));
        assertEquals("git", StageIconMatcher.matchIcon("git clone", false));
        assertEquals("git", StageIconMatcher.matchIcon("SCM Update", false));

        assertEquals("helm", StageIconMatcher.matchIcon("HELM", false));
        assertEquals("helm", StageIconMatcher.matchIcon("Chart Package", false));
        assertEquals("helm", StageIconMatcher.matchIcon("k8s manifest", false));
        assertEquals("helm", StageIconMatcher.matchIcon("Argo Deploy", false));
        assertEquals("helm", StageIconMatcher.matchIcon("Rollout Canary", false));
        assertEquals("helm", StageIconMatcher.matchIcon("Release Prod", false));

        assertEquals("docker", StageIconMatcher.matchIcon("Docker Image", false));
        assertEquals("docker", StageIconMatcher.matchIcon("Kaniko Push Registry", false));
        assertEquals("docker", StageIconMatcher.matchIcon("Buildah Container", false));

        assertEquals("build", StageIconMatcher.matchIcon("Build", false));
        assertEquals("build", StageIconMatcher.matchIcon("Compile Java", false));
        assertEquals("build", StageIconMatcher.matchIcon("Package JAR", false));
        assertEquals("build", StageIconMatcher.matchIcon("Maven Compile", false));

        assertEquals("db", StageIconMatcher.matchIcon("Flyway Migrate", false));
        assertEquals("db", StageIconMatcher.matchIcon("Liquibase SQL", false));
        assertEquals("db", StageIconMatcher.matchIcon("Postgres Schema", false));

        assertEquals("artifact", StageIconMatcher.matchIcon("Publish Nexus", false));
        assertEquals("artifact", StageIconMatcher.matchIcon("Upload Artifactory", false));

        assertEquals("vault", StageIconMatcher.matchIcon("Vault Secrets", false));
        assertEquals("vault", StageIconMatcher.matchIcon("KMS Token", false));

        assertEquals("terraform", StageIconMatcher.matchIcon("Terraform Plan", false));
        assertEquals("terraform", StageIconMatcher.matchIcon("TF Apply", false));
        assertEquals("terraform", StageIconMatcher.matchIcon("Ansible Provision", false));

        assertEquals("shield", StageIconMatcher.matchIcon("Verify limits", false));
        assertEquals("shield", StageIconMatcher.matchIcon("Lint Check", false));
        assertEquals("shield", StageIconMatcher.matchIcon("DepCheck", false));
        assertEquals("shield", StageIconMatcher.matchIcon("SonarQube", false));
        assertEquals("shield", StageIconMatcher.matchIcon("Security Scan", false));
        assertEquals("shield", StageIconMatcher.matchIcon("SCA", false));
        assertEquals("shield", StageIconMatcher.matchIcon("Quality Gate", false));

        assertEquals("test", StageIconMatcher.matchIcon("UnitTest", false));
        assertEquals("test", StageIconMatcher.matchIcon("Test Suite", false));
        assertEquals("test", StageIconMatcher.matchIcon("QA Smoke", false));
        assertEquals("test", StageIconMatcher.matchIcon("E2E Browser", false));

        assertEquals("notify", StageIconMatcher.matchIcon("Notify Slack", false));
        assertEquals("notify", StageIconMatcher.matchIcon("Telegram Alert", false));

        assertEquals("approve", StageIconMatcher.matchIcon("Manual Approval", false));
        assertEquals("approve", StageIconMatcher.matchIcon("Signoff Gate", false));

        assertEquals("perf", StageIconMatcher.matchIcon("K6 Load", false));
        assertEquals("perf", StageIconMatcher.matchIcon("JMeter Stress", false));

        assertEquals("cleanup", StageIconMatcher.matchIcon("Cleanup Workspace", false));
        assertEquals("cleanup", StageIconMatcher.matchIcon("Teardown Env", false));

        assertEquals("default", StageIconMatcher.matchIcon("getFpData", false));
        assertEquals("default", StageIconMatcher.matchIcon("Prepare Metadata", false));
    }

    @Test
    public void matchesDownstreamHubCategories() {
        assertEquals("sca", StageIconMatcher.matchIcon("SCA", true));
        assertEquals("sca", StageIconMatcher.matchIcon("SCA (2)", true));
        assertEquals("sca", StageIconMatcher.matchIcon("Security Scan", true));
        assertEquals("sca", StageIconMatcher.matchIcon("Sonar Analysis", true));
        assertEquals("sca", StageIconMatcher.matchIcon("Compliance Audit", true));

        assertEquals("argo", StageIconMatcher.matchIcon("Argo Deploy", true));
        assertEquals("argo", StageIconMatcher.matchIcon("Deploy Production", true));
        assertEquals("argo", StageIconMatcher.matchIcon("Trigger Child", true));
    }

    @Test
    public void isCaseInsensitiveAndHandlesMixedNamesByPrecedence() {
        assertEquals("git", StageIconMatcher.matchIcon("CHECKOUT_SCM", false));
        assertEquals("helm", StageIconMatcher.matchIcon("hElM-dEpLoY", false));
        assertEquals("docker", StageIconMatcher.matchIcon("DOCKER_BUILD", false));
        assertEquals("build", StageIconMatcher.matchIcon("mAvEn_CoMpIlE", false));
        assertEquals("shield", StageIconMatcher.matchIcon("sOnAr-VeRiFy", false));
        assertEquals("test", StageIconMatcher.matchIcon("e2e_UNIT", false));
        assertEquals("sca", StageIconMatcher.matchIcon("sEcUrItY-gAtE", true));

        // Precedence: git > helm > docker > build > shield > test
        assertEquals("git", StageIconMatcher.matchIcon("Git Deploy Build", false));
        assertEquals("helm", StageIconMatcher.matchIcon("Helm Build Package", false));
        assertEquals("docker", StageIconMatcher.matchIcon("Docker Build", false));
        assertEquals("build", StageIconMatcher.matchIcon("Build and Test", false));
        assertEquals("shield", StageIconMatcher.matchIcon("Verify Unit", false));
    }

    @Test
    public void customMappingsOverrideBuiltInsAndIgnoreCommentsAndInvalidRegex() {
        String custom = "# Comment line\n"
                + "// Another comment\n"
                + "[invalid-regex(=vault\n"
                + "missing-equals-line\n"
                + "smoke-check=PERF\n"
                + "^custom-sec$=vault\n";

        // Custom regex overrides default and built-ins
        assertEquals("perf", StageIconMatcher.matchIcon("Smoke-Check Prod", false, custom));
        assertEquals("vault", StageIconMatcher.matchIcon("custom-sec", true, custom));

        // Unmatched stages still fall through to hubs and built-in rules
        assertEquals("sca", StageIconMatcher.matchIcon("SCA", true, custom));
        assertEquals("git", StageIconMatcher.matchIcon("Checkout", false, custom));
        assertEquals("default", StageIconMatcher.matchIcon("OtherStep", false, custom));
    }

    @Test
    public void configuredDownstreamHubHandlesCustomAndInvalidRegexFallback() {
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub(null, ".*"));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("   ", ".*"));

        // Blank/null pattern uses default downstream pattern
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("SCA (2)", null));
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("Argo Deploy", ""));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("UnitTest", "   "));

        // Valid custom pattern
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("Trigger Downstream", "(?i).*downstream.*"));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("SCA", "(?i).*downstream.*"));

        // Invalid regex falls back gracefully to default pattern
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("SCA", "[unclosed("));
        assertTrue(StageIconMatcher.isConfiguredDownstreamHub("Argo Deploy", "*invalid?("));
        assertFalse(StageIconMatcher.isConfiguredDownstreamHub("Checkout", "[unclosed("));
    }
}
