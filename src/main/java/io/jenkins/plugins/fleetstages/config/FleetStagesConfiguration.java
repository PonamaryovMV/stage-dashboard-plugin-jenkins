package io.jenkins.plugins.fleetstages.config;

import hudson.Extension;
import hudson.util.FormValidation;
import io.jenkins.plugins.fleetstages.api.FleetDiagnosticsSupport;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.service.StageIconMatcher;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import jenkins.model.GlobalConfiguration;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.StaplerRequest;
import org.kohsuke.stapler.verb.POST;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * Global configuration for Jenkins Fleet Stages Plugin.
 */
@Extension
public class FleetStagesConfiguration extends GlobalConfiguration {

    private int maxRunsPerFolder = 300;
    private int defaultRunLimit = 5;
    private int maxDownstreamDepth = 2;
    private String downstreamStagePatterns = "(?i).*(sca|argo\\s*deploy|deploy|security).*";
    private boolean enableJobPageView = true;
    private boolean enableRunPageView = true;
    private boolean enableFailureClustering = true;
    private List<IconMappingRule> iconRules = new ArrayList<>();
    private boolean iconRulesInitialized = false;
    private boolean allowAllAuthenticated = true;
    private String allowedGroups = "";
    private List<ArgoClusterConfig> argoClusters = new ArrayList<>();
    private boolean hideArgoChildResourcesOverLimit = true;
    private int maxArgoChildResources = 50;
    private Integer parallelCollapseThreshold = 6;

    public FleetStagesConfiguration() {
        load();
        ensureDefaultIconRules();
    }

    private Object readResolve() {
        ensureDefaultIconRules();
        if (parallelCollapseThreshold == null) {
            parallelCollapseThreshold = 6;
        }
        return this;
    }

    private void ensureDefaultIconRules() {
        if (!iconRulesInitialized) {
            this.iconRules = new ArrayList<>(StageIconMatcher.defaultIconRules());
            this.iconRulesInitialized = true;
        }
    }

    public static FleetStagesConfiguration get() {
        return GlobalConfiguration.all().get(FleetStagesConfiguration.class);
    }

    public int getMaxRunsPerFolder() {
        return maxRunsPerFolder;
    }

    public void setMaxRunsPerFolder(int maxRunsPerFolder) {
        this.maxRunsPerFolder = Math.max(50, Math.min(1000, maxRunsPerFolder));
        save();
        FleetRunIndex.get().trimToCapacity();
    }

    public int getDefaultRunLimit() {
        return defaultRunLimit;
    }

    public void setDefaultRunLimit(int defaultRunLimit) {
        this.defaultRunLimit = Math.max(1, Math.min(100, defaultRunLimit));
        save();
    }

    public int getMaxDownstreamDepth() {
        return maxDownstreamDepth;
    }

    public void setMaxDownstreamDepth(int maxDownstreamDepth) {
        this.maxDownstreamDepth = Math.max(1, Math.min(3, maxDownstreamDepth));
        save();
    }

    public String getDownstreamStagePatterns() {
        return downstreamStagePatterns;
    }

    public void setDownstreamStagePatterns(String downstreamStagePatterns) {
        this.downstreamStagePatterns = downstreamStagePatterns;
        save();
    }

    public boolean isEnableJobPageView() {
        return enableJobPageView;
    }

    public void setEnableJobPageView(boolean enableJobPageView) {
        this.enableJobPageView = enableJobPageView;
        save();
    }

    public boolean isEnableRunPageView() {
        return enableRunPageView;
    }

    public void setEnableRunPageView(boolean enableRunPageView) {
        this.enableRunPageView = enableRunPageView;
        save();
    }

    public boolean isEnableFailureClustering() {
        return enableFailureClustering;
    }

    public void setEnableFailureClustering(boolean enableFailureClustering) {
        this.enableFailureClustering = enableFailureClustering;
        save();
    }

    public List<IconMappingRule> getIconRules() {
        ensureDefaultIconRules();
        return iconRules != null ? iconRules : new ArrayList<>();
    }

    public void setIconRules(List<IconMappingRule> iconRules) {
        this.iconRules = iconRules != null ? new ArrayList<>(iconRules) : new ArrayList<>();
        this.iconRulesInitialized = true;
        save();
        GraphCache.get().clear();
    }

    @POST
    public FormValidation doResetIconRules() {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        this.iconRules = new ArrayList<>(StageIconMatcher.defaultIconRules());
        this.iconRulesInitialized = true;
        save();
        GraphCache.get().clear();
        return FormValidation.ok("Default icon rules restored. Reload this page to view them.");
    }

    public boolean isAllowAllAuthenticated() {
        return allowAllAuthenticated;
    }

    public void setAllowAllAuthenticated(boolean allowAllAuthenticated) {
        this.allowAllAuthenticated = allowAllAuthenticated;
        save();
    }

    public String getAllowedGroups() {
        return allowedGroups;
    }

    public void setAllowedGroups(String allowedGroups) {
        this.allowedGroups = allowedGroups != null ? allowedGroups : "";
        save();
    }

    public List<ArgoClusterConfig> getArgoClusters() {
        return argoClusters != null ? argoClusters : new ArrayList<>();
    }

    public void setArgoClusters(List<ArgoClusterConfig> argoClusters) {
        this.argoClusters = argoClusters != null ? new ArrayList<>(argoClusters) : new ArrayList<>();
        save();
    }

    public boolean isHideArgoChildResourcesOverLimit() {
        return hideArgoChildResourcesOverLimit;
    }

    public void setHideArgoChildResourcesOverLimit(boolean hideArgoChildResourcesOverLimit) {
        this.hideArgoChildResourcesOverLimit = hideArgoChildResourcesOverLimit;
        save();
    }

    public int getMaxArgoChildResources() {
        return maxArgoChildResources;
    }

    public void setMaxArgoChildResources(int maxArgoChildResources) {
        this.maxArgoChildResources = Math.max(1, Math.min(2000, maxArgoChildResources));
        save();
    }

    public int getParallelCollapseThreshold() {
        return parallelCollapseThreshold != null ? parallelCollapseThreshold : 6;
    }

    public void setParallelCollapseThreshold(int parallelCollapseThreshold) {
        this.parallelCollapseThreshold = Math.max(0, Math.min(100, parallelCollapseThreshold));
        save();
    }

    /**
     * Resolves an Argo CD cluster config by exact {@code env.FLEET_ARGOCD_CLUSTER} (trimmed, case-insensitive).
     */
    public ArgoClusterConfig findClusterByName(String clusterName) {
        if (clusterName == null || clusterName.isBlank() || argoClusters == null) {
            return null;
        }
        String needle = clusterName.trim();
        for (ArgoClusterConfig cluster : argoClusters) {
            if (cluster != null && cluster.getClusterName() != null
                    && cluster.getClusterName().trim().equalsIgnoreCase(needle)) {
                return cluster;
            }
        }
        return null;
    }

    /**
     * Checks FR-24 global dashboard/API access restriction by group or user name.
     */
    public boolean hasDashboardAccess() {
        if (allowAllAuthenticated) {
            return true;
        }
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null || jenkins.hasPermission(Jenkins.ADMINISTER)) {
            return true;
        }
        Set<String> allowed = parseAllowedEntries(allowedGroups);
        if (allowed.isEmpty()) {
            return false;
        }
        Authentication auth = Jenkins.getAuthentication2();
        String name = auth.getName();
        if (name != null && allowed.contains(name.trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        for (GrantedAuthority authority : auth.getAuthorities()) {
            if (authority != null && authority.getAuthority() != null) {
                String authName = authority.getAuthority().trim().toLowerCase(Locale.ROOT);
                if (allowed.contains(authName)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<String> parseAllowedEntries(String raw) {
        Set<String> entries = new HashSet<>();
        if (raw == null || raw.isBlank()) {
            return entries;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                entries.add(trimmed);
            }
        }
        return entries;
    }

    public String getDiagnosticsSummary() {
        return FleetDiagnosticsSupport.buildAdminSummary();
    }

    @Override
    public boolean configure(StaplerRequest req, JSONObject json) throws FormException {
        if (!json.has("argoClusters")) {
            this.argoClusters = new ArrayList<>();
        }
        if (!json.has("iconRules")) {
            this.iconRules = new ArrayList<>();
        }
        this.iconRulesInitialized = true;
        req.bindJSON(this, json);
        save();
        GraphCache.get().clear();
        return true;
    }
}
