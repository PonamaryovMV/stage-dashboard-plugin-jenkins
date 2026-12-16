package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.config.IconMappingRule;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import jenkins.model.Jenkins;

/**
 * Classifies pipeline stage names into 61 Semantic Icons using configurable
 * {@link IconMappingRule} entries from {@link FleetStagesConfiguration},
 * downstream hubs, and built-in fallback rules.
 */
public final class StageIconMatcher {

    private static final Logger LOGGER = Logger.getLogger(StageIconMatcher.class.getName());

    private static final Pattern HUB_SCA_PATTERN =
            Pattern.compile("sca|security|sonar|audit", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEFAULT_DOWNSTREAM_PATTERN =
            Pattern.compile("(?i).*(sca|argo\\s*deploy|deploy|security).*");

    private static volatile String cachedHubRaw;
    private static volatile Pattern cachedHubPattern = DEFAULT_DOWNSTREAM_PATTERN;

    private static final Map<String, Pattern> BUILTIN_RULES = new LinkedHashMap<>();

    static {
        BUILTIN_RULES.put("sast", Pattern.compile("\\bsast\\b|semgrep|bandit|gosec|checkmarx|fortify", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("dast", Pattern.compile("\\bdast\\b|owasp|burp|nuclei|arachni|\\bzap\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("qualitygate", Pattern.compile("quality\\s*gate|\\bqg\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("verify", Pattern.compile("verify|lint|depcheck", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("sonar", Pattern.compile("sonar", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("trivy", Pattern.compile("trivy", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("unittest", Pattern.compile("unit\\s*test", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("playwright", Pattern.compile("playwright", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("cypress", Pattern.compile("cypress", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("selenium", Pattern.compile("selenium", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("jmeter", Pattern.compile("jmeter", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("perf", Pattern.compile("perf|\\bload\\b|bench|stress|\\bk6\\b|gatling", Pattern.CASE_INSENSITIVE));

        BUILTIN_RULES.put("argo", Pattern.compile("argo", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("kubernetes", Pattern.compile("kubernetes|\\bk8s\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("openshift", Pattern.compile("openshift|\\bocp\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("helm", Pattern.compile("helm|chart|manifest|rollout|release", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("deploy", Pattern.compile("deploy", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("docker", Pattern.compile("docker|container|kaniko|buildah|registry|image", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("ansible", Pattern.compile("ansible", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("terraform", Pattern.compile("terraform|\\btf\\b|iac|pulumi|infra|provision", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("approve", Pattern.compile("approve|approval|input|manual|gate|confirm|signoff", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("cleanup", Pattern.compile("clean|cleanup|purge|prune|destroy|teardown|\\bgc\\b", Pattern.CASE_INSENSITIVE));

        BUILTIN_RULES.put("bitbucket", Pattern.compile("bitbucket", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("gitlab", Pattern.compile("gitlab", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("github", Pattern.compile("github", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("git", Pattern.compile("checkout|git|clone|scm", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("jira", Pattern.compile("jira", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("confluence", Pattern.compile("confluence", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("slack", Pattern.compile("slack", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("telegram", Pattern.compile("telegram", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("notify", Pattern.compile("notify|email|mail|alert|webhook|teams", Pattern.CASE_INSENSITIVE));

        BUILTIN_RULES.put("opentelemetry", Pattern.compile("opentelemetry|\\botel\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("prometheus", Pattern.compile("prometheus", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("grafana", Pattern.compile("grafana", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("apihub", Pattern.compile("apihub|api\\s*hub", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("cmdb", Pattern.compile("\\bcmdb\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("config", Pattern.compile("config", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("json", Pattern.compile("\\bjson\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("db", Pattern.compile("\\bdb\\b|sql|flyway|liquibase|migrat|postgres|mysql|mongo|schema", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("kafka", Pattern.compile("kafka", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("redis", Pattern.compile("redis", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("nginx", Pattern.compile("nginx", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("nexus", Pattern.compile("nexus", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("artifactory", Pattern.compile("artifactory", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("harbor", Pattern.compile("harbor", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("artifact", Pattern.compile("artifact|publish|upload|jar|wheel|archive", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("vault", Pattern.compile("vault|secret|kms|cert|certificate|key|token|cred", Pattern.CASE_INSENSITIVE));

        BUILTIN_RULES.put("maven", Pattern.compile("maven|\\bmvn\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("gradle", Pattern.compile("gradle", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("npm", Pattern.compile("\\bnpm\\b|yarn|pnpm", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("nodejs", Pattern.compile("node\\.?js", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("python", Pattern.compile("python|pytest|pip", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("go", Pattern.compile("golang|\\bgo\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("dotnet", Pattern.compile("dotnet|\\.net|msbuild", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("rust", Pattern.compile("\\brust\\b|cargo", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("cpp", Pattern.compile("c\\+\\+|\\bcpp\\b|cmake", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("java", Pattern.compile("\\bjava\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("build", Pattern.compile("build|compile|package", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("sca", Pattern.compile("\\bsca\\b", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("shield", Pattern.compile("sec|quality", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("test", Pattern.compile("test|unit|\\bqa\\b|e2e", Pattern.CASE_INSENSITIVE));
    }

    private StageIconMatcher() {
    }

    /**
     * Returns the default ordered list of {@link IconMappingRule} entries used to
     * pre-populate {@link FleetStagesConfiguration} on first start or reset.
     */
    public static List<IconMappingRule> defaultIconRules() {
        List<IconMappingRule> defaults = new ArrayList<>(BUILTIN_RULES.size());
        for (Map.Entry<String, Pattern> entry : BUILTIN_RULES.entrySet()) {
            String key = entry.getKey();
            defaults.add(new IconMappingRule(
                    IconMappingRule.MATCH_REGEX,
                    entry.getValue().pattern(),
                    IconMappingRule.IconCatalog.categoryForIcon(key),
                    key));
        }
        return Collections.unmodifiableList(defaults);
    }

    /**
     * Maps a stage name and downstream presence to a Semantic Icon key,
     * reading configured {@link IconMappingRule} entries from {@link FleetStagesConfiguration}.
     */
    public static String matchIcon(String stageName, boolean hasDownstream) {
        List<IconMappingRule> rules = null;
        if (Jenkins.getInstanceOrNull() != null) {
            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            if (cfg != null) {
                rules = cfg.getIconRules();
            }
        }
        return matchIcon(stageName, hasDownstream, rules);
    }

    /**
     * Maps a stage name and downstream presence to a Semantic Icon key using explicit {@code rules}.
     */
    public static String matchIcon(String stageName, boolean hasDownstream, List<IconMappingRule> rules) {
        if (stageName == null || stageName.isBlank()) {
            return "default";
        }
        if (rules != null) {
            for (IconMappingRule rule : rules) {
                if (rule != null && rule.matches(stageName)) {
                    return rule.getIconKey();
                }
            }
        }
        if (hasDownstream) {
            return HUB_SCA_PATTERN.matcher(stageName).find() ? "sca" : "argo";
        }
        for (Map.Entry<String, Pattern> rule : BUILTIN_RULES.entrySet()) {
            if (rule.getValue().matcher(stageName).find()) {
                return rule.getKey();
            }
        }
        return "default";
    }

    /**
     * Checks whether a stage name matches the configured downstream hub regex pattern,
     * falling back gracefully to the default pattern on null/blank or invalid regex.
     */
    public static boolean isConfiguredDownstreamHub(String stageName, String regexPattern) {
        if (stageName == null || stageName.isBlank()) {
            return false;
        }
        if (regexPattern == null || regexPattern.isBlank()) {
            return DEFAULT_DOWNSTREAM_PATTERN.matcher(stageName).find();
        }
        Pattern compiled = compileHubPattern(regexPattern);
        return compiled.matcher(stageName).find();
    }

    private static Pattern compileHubPattern(String regexPattern) {
        if (regexPattern.equals(cachedHubRaw)) {
            return cachedHubPattern;
        }
        try {
            Pattern p = Pattern.compile(regexPattern);
            cachedHubPattern = p;
            cachedHubRaw = regexPattern;
            return p;
        } catch (PatternSyntaxException ex) {
            LOGGER.log(Level.WARNING, "Invalid downstream stage regex pattern: {0}", regexPattern);
            return DEFAULT_DOWNSTREAM_PATTERN;
        }
    }
}
