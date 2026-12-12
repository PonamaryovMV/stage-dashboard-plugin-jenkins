package io.jenkins.plugins.fleetstages.config;

import hudson.Extension;
import jenkins.model.GlobalConfiguration;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.StaplerRequest;

/**
 * Global configuration for Jenkins Fleet Stages Plugin.
 */
@Extension
public class FleetStagesConfiguration extends GlobalConfiguration {

    private int maxRunsPerFolder = 300;
    private int defaultRunLimit = 25;
    private int maxDownstreamDepth = 2;
    private String downstreamStagePatterns = "(?i).*(sca|argo\\s*deploy|deploy|security).*";
    private boolean enableJobPageView = true;
    private String customIconMappings = "";

    public FleetStagesConfiguration() {
        load();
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
    }

    public int getDefaultRunLimit() {
        return defaultRunLimit;
    }

    public void setDefaultRunLimit(int defaultRunLimit) {
        this.defaultRunLimit = Math.max(5, Math.min(100, defaultRunLimit));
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

    public String getCustomIconMappings() {
        return customIconMappings;
    }

    public void setCustomIconMappings(String customIconMappings) {
        this.customIconMappings = customIconMappings != null ? customIconMappings : "";
        save();
    }

    @Override
    public boolean configure(StaplerRequest req, JSONObject json) throws FormException {
        req.bindJSON(this, json);
        save();
        return true;
    }
}
