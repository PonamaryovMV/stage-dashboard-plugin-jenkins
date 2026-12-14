package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import jenkins.model.Jenkins;

/**
 * Classifies pipeline stage names into 16 Icon Pack C semantic hints, downstream hubs,
 * and user-defined custom regex mappings from {@link FleetStagesConfiguration}.
 */
public final class StageIconMatcher {

    private static final Logger LOGGER = Logger.getLogger(StageIconMatcher.class.getName());

    private static final Pattern HUB_SCA_PATTERN =
            Pattern.compile("sca|security|sonar|audit", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEFAULT_DOWNSTREAM_PATTERN =
            Pattern.compile("(?i).*(sca|argo\\s*deploy|deploy|security).*");

    private static volatile String cachedCustomRaw;
    private static volatile List<CustomRule> cachedCustomRules = Collections.emptyList();
    private static volatile String cachedHubRaw;
    private static volatile Pattern cachedHubPattern = DEFAULT_DOWNSTREAM_PATTERN;

    private static final Map<String, Pattern> BUILTIN_RULES = new LinkedHashMap<>();

    static {
        BUILTIN_RULES.put("git", Pattern.compile("checkout|git|clone|scm", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("helm", Pattern.compile(
                "helm|chart|k8s|manifest|argo|deploy|rollout|release", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("docker", Pattern.compile(
                "docker|container|kaniko|buildah|registry|image", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("build", Pattern.compile(
                "build|compile|maven|gradle|npm|yarn|package", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("db", Pattern.compile(
                "db|sql|flyway|liquibase|migrat|postgres|mysql|mongo|schema", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("artifact", Pattern.compile(
                "artifact|nexus|artifactory|publish|upload|jar|wheel|archive", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("vault", Pattern.compile(
                "vault|secret|kms|cert|certificate|key|token|cred", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("terraform", Pattern.compile(
                "terraform|\\btf\\b|iac|ansible|pulumi|infra|provision", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("shield", Pattern.compile(
                "verify|lint|depcheck|sonar|sec|sca|quality", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("test", Pattern.compile("test|unit|qa|e2e", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("notify", Pattern.compile(
                "notify|slack|telegram|email|mail|alert|webhook|teams", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("approve", Pattern.compile(
                "approve|approval|input|manual|gate|confirm|signoff", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("perf", Pattern.compile(
                "perf|load|bench|stress|jmeter|k6|gatling", Pattern.CASE_INSENSITIVE));
        BUILTIN_RULES.put("cleanup", Pattern.compile(
                "clean|cleanup|purge|prune|destroy|teardown|\\bgc\\b", Pattern.CASE_INSENSITIVE));
    }

    private StageIconMatcher() {
    }

    /**
     * Maps a stage name and downstream presence to an Icon Pack C hint,
     * applying custom regex mappings from {@link FleetStagesConfiguration} first.
     */
    public static String matchIcon(String stageName, boolean hasDownstream) {
        String customMappings = null;
        if (Jenkins.getInstanceOrNull() != null) {
            FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
            if (cfg != null) {
                customMappings = cfg.getCustomIconMappings();
            }
        }
        return matchIcon(stageName, hasDownstream, customMappings);
    }

    /**
     * Maps a stage name and downstream presence to an Icon Pack C hint using explicit {@code customMappings}
     * ({@code regex=iconKey} lines).
     */
    public static String matchIcon(String stageName, boolean hasDownstream, String customMappings) {
        if (stageName == null || stageName.isBlank()) {
            return "default";
        }
        String custom = matchCustomMappings(stageName, customMappings);
        if (custom != null) {
            return custom;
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

    private static String matchCustomMappings(String stageName, String customMappings) {
        if (customMappings == null || customMappings.isBlank()) {
            return null;
        }
        for (CustomRule rule : compileCustomRules(customMappings)) {
            if (rule.pattern.matcher(stageName).find()) {
                return rule.iconKey;
            }
        }
        return null;
    }

    private static List<CustomRule> compileCustomRules(String customMappings) {
        if (customMappings.equals(cachedCustomRaw)) {
            return cachedCustomRules;
        }
        List<CustomRule> rules = new ArrayList<>();
        for (String rawLine : customMappings.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                continue;
            }
            int eq = line.lastIndexOf('=');
            if (eq <= 0 || eq >= line.length() - 1) {
                continue;
            }
            String regex = line.substring(0, eq).trim();
            String iconKey = line.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
            if (regex.isEmpty() || iconKey.isEmpty()) {
                continue;
            }
            try {
                rules.add(new CustomRule(Pattern.compile(regex, Pattern.CASE_INSENSITIVE), iconKey));
            } catch (PatternSyntaxException ex) {
                LOGGER.log(Level.FINE, "Ignoring invalid custom icon regex: {0}", regex);
            }
        }
        List<CustomRule> frozen = Collections.unmodifiableList(rules);
        cachedCustomRules = frozen;
        cachedCustomRaw = customMappings;
        return frozen;
    }

    private static final class CustomRule {
        private final Pattern pattern;
        private final String iconKey;

        private CustomRule(Pattern pattern, String iconKey) {
            this.pattern = pattern;
            this.iconKey = iconKey;
        }
    }
}
