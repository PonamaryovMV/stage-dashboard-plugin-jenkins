package io.jenkins.plugins.fleetstages.config;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.AbstractDescribableImpl;
import hudson.model.Descriptor;
import hudson.util.ListBoxModel;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.QueryParameter;

/**
 * Configurable rule mapping a pipeline stage name (by substring, exact name, or regex)
 * to a Semantic Icon key from the 61-icon registry.
 */
public class IconMappingRule extends AbstractDescribableImpl<IconMappingRule> {

    private static final Logger LOGGER = Logger.getLogger(IconMappingRule.class.getName());

    public static final String MATCH_CONTAINS = "CONTAINS";
    public static final String MATCH_EXACT = "EXACT";
    public static final String MATCH_REGEX = "REGEX";

    private String matchType;
    private String pattern;
    private String category;
    private String iconKey;
    private transient volatile Pattern compiledPattern;

    @DataBoundConstructor
    public IconMappingRule(String matchType, String pattern, String category, String iconKey) {
        this.matchType = normalizeMatchType(matchType);
        this.pattern = pattern != null ? pattern.trim() : "";
        this.iconKey = iconKey != null ? iconKey.trim().toLowerCase(Locale.ROOT) : "default";
        this.category = normalizeCategory(category, this.iconKey);
    }

    public String getMatchType() {
        return normalizeMatchType(matchType);
    }

    public void setMatchType(String matchType) {
        this.matchType = normalizeMatchType(matchType);
        this.compiledPattern = null;
    }

    public String getPattern() {
        return pattern != null ? pattern : "";
    }

    public void setPattern(String pattern) {
        this.pattern = pattern != null ? pattern.trim() : "";
        this.compiledPattern = null;
    }

    public String getCategory() {
        return normalizeCategory(category, getIconKey());
    }

    public void setCategory(String category) {
        this.category = normalizeCategory(category, getIconKey());
    }

    public String getIconKey() {
        return iconKey != null && !iconKey.isBlank() ? iconKey : "default";
    }

    public void setIconKey(String iconKey) {
        this.iconKey = iconKey != null ? iconKey.trim().toLowerCase(Locale.ROOT) : "default";
    }

    /**
     * Checks whether {@code stageName} matches this rule (case-insensitive).
     */
    public boolean matches(String stageName) {
        if (stageName == null || stageName.isBlank() || pattern == null || pattern.isBlank()) {
            return false;
        }
        Pattern compiled = getOrCompilePattern();
        return compiled != null && compiled.matcher(stageName).find();
    }

    private Pattern getOrCompilePattern() {
        Pattern cached = compiledPattern;
        if (cached != null) {
            return cached;
        }
        String raw = getPattern();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            String type = getMatchType();
            Pattern p;
            if (MATCH_EXACT.equals(type)) {
                p = Pattern.compile("^" + Pattern.quote(raw) + "$", Pattern.CASE_INSENSITIVE);
            } else if (MATCH_CONTAINS.equals(type)) {
                p = Pattern.compile(Pattern.quote(raw), Pattern.CASE_INSENSITIVE);
            } else {
                p = Pattern.compile(raw, Pattern.CASE_INSENSITIVE);
            }
            compiledPattern = p;
            return p;
        } catch (PatternSyntaxException ex) {
            LOGGER.log(Level.FINE, "Ignoring invalid icon mapping regex: {0}", raw);
            return null;
        }
    }

    private static String normalizeMatchType(String raw) {
        if (MATCH_EXACT.equalsIgnoreCase(raw)) {
            return MATCH_EXACT;
        }
        if (MATCH_REGEX.equalsIgnoreCase(raw)) {
            return MATCH_REGEX;
        }
        return MATCH_CONTAINS;
    }

    private static String normalizeCategory(String raw, String iconKey) {
        if (raw != null && IconCatalog.CATEGORIES.containsKey(raw)) {
            return raw;
        }
        return IconCatalog.categoryForIcon(iconKey);
    }

    @Extension
    public static class DescriptorImpl extends Descriptor<IconMappingRule> {

        @NonNull
        @Override
        public String getDisplayName() {
            return "Icon Mapping Rule";
        }

        public ListBoxModel doFillMatchTypeItems() {
            ListBoxModel items = new ListBoxModel();
            items.add("Contains (substring)", MATCH_CONTAINS);
            items.add("Exact Stage Name", MATCH_EXACT);
            items.add("Regex", MATCH_REGEX);
            return items;
        }

        public ListBoxModel doFillCategoryItems() {
            ListBoxModel items = new ListBoxModel();
            for (Map.Entry<String, String> entry : IconCatalog.CATEGORIES.entrySet()) {
                items.add(entry.getValue(), entry.getKey());
            }
            return items;
        }

        public ListBoxModel doFillIconKeyItems(
                @QueryParameter String category, @QueryParameter String iconKey) {
            String cat = (category != null && IconCatalog.CATEGORIES.containsKey(category))
                    ? category
                    : IconCatalog.categoryForIcon(iconKey);
            ListBoxModel items = new ListBoxModel();
            List<IconCatalog.IconOption> options = IconCatalog.ICONS_BY_CATEGORY.getOrDefault(
                    cat, Collections.emptyList());
            boolean foundCurrent = false;
            for (IconCatalog.IconOption opt : options) {
                items.add(opt.label + " (" + opt.key + ")", opt.key);
                if (opt.key.equalsIgnoreCase(iconKey)) {
                    foundCurrent = true;
                }
            }
            if (iconKey != null && !iconKey.isBlank() && !foundCurrent) {
                items.add(iconKey, iconKey);
            }
            return items;
        }
    }

    /**
     * Categorized 61-icon catalog shared between the UI dropdowns and default rules.
     */
    public static final class IconCatalog {
        public static final Map<String, String> CATEGORIES;
        public static final Map<String, List<IconOption>> ICONS_BY_CATEGORY;
        private static final Map<String, String> ICON_TO_CATEGORY = new LinkedHashMap<>();

        static {
            Map<String, String> cats = new LinkedHashMap<>();
            cats.put("sec", "Sec / QA");
            cats.put("ops", "K8s / Deploy / GitOps");
            cats.put("scm", "SCM / Trackers / Chat");
            cats.put("infra", "Infra / Obs / Config");
            cats.put("lang", "Build / Languages");
            CATEGORIES = Collections.unmodifiableMap(cats);

            Map<String, List<IconOption>> byCat = new LinkedHashMap<>();
            byCat.put("sec", List.of(
                    opt("sast", "SAST"), opt("dast", "DAST"), opt("sca", "SCA"),
                    opt("shield", "Shield"), opt("qualitygate", "QualityGate"), opt("verify", "Verify"),
                    opt("sonar", "Sonar"), opt("trivy", "Trivy"), opt("vault", "Vault"),
                    opt("unittest", "UnitTests"), opt("test", "Test"), opt("playwright", "Playwright"),
                    opt("cypress", "Cypress"), opt("selenium", "Selenium"), opt("jmeter", "JMeter"),
                    opt("perf", "Perf / k6")));
            byCat.put("ops", List.of(
                    opt("argo", "Argo CD"), opt("kubernetes", "Kubernetes"), opt("openshift", "OpenShift"),
                    opt("helm", "Helm"), opt("deploy", "Deploy"), opt("docker", "Docker"),
                    opt("terraform", "Terraform"), opt("ansible", "Ansible"), opt("approve", "Approve"),
                    opt("cleanup", "Cleanup")));
            byCat.put("scm", List.of(
                    opt("git", "Git"), opt("bitbucket", "Bitbucket"), opt("gitlab", "GitLab"),
                    opt("github", "GitHub"), opt("jira", "Jira"), opt("confluence", "Confluence"),
                    opt("slack", "Slack"), opt("telegram", "Telegram"), opt("notify", "Notify")));
            byCat.put("infra", List.of(
                    opt("opentelemetry", "OpenTelemetry"), opt("prometheus", "Prometheus"), opt("grafana", "Grafana"),
                    opt("apihub", "API Hub"), opt("cmdb", "CMDB"), opt("config", "Config"),
                    opt("json", "JSON"), opt("db", "DB"), opt("kafka", "Kafka"),
                    opt("redis", "Redis"), opt("nginx", "Nginx"), opt("nexus", "Nexus"),
                    opt("artifactory", "Artifactory"), opt("harbor", "Harbor"), opt("artifact", "Artifact")));
            byCat.put("lang", List.of(
                    opt("build", "Build"), opt("maven", "Maven"), opt("gradle", "Gradle"),
                    opt("java", "Java"), opt("nodejs", "Node.js"), opt("npm", "NPM"),
                    opt("python", "Python"), opt("go", "Go"), opt("dotnet", ".NET"),
                    opt("rust", "Rust"), opt("cpp", "C++"), opt("default", "Default")));
            ICONS_BY_CATEGORY = Collections.unmodifiableMap(byCat);

            for (Map.Entry<String, List<IconOption>> e : byCat.entrySet()) {
                for (IconOption o : e.getValue()) {
                    ICON_TO_CATEGORY.put(o.key, e.getKey());
                }
            }
        }

        private IconCatalog() {
        }

        public static String categoryForIcon(String iconKey) {
            if (iconKey == null) {
                return "sec";
            }
            return ICON_TO_CATEGORY.getOrDefault(iconKey.trim().toLowerCase(Locale.ROOT), "sec");
        }

        private static IconOption opt(String key, String label) {
            return new IconOption(key, label);
        }

        public static final class IconOption {
            public final String key;
            public final String label;

            private IconOption(String key, String label) {
                this.key = key;
                this.label = label;
            }
        }
    }
}
