package io.jenkins.plugins.fleetstages.action;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.Extension;
import hudson.model.RootAction;
import io.jenkins.plugins.fleetstages.api.FleetStagesRestApi;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import jenkins.model.Jenkins;

/**
 * Global left-sidebar action providing a root-level Fleet Stages view across all readable folders.
 */
@Extension
public class FleetStagesRootAction implements RootAction {

    public static final String ICON_NAME = "symbol-fleet-stages plugin-fleet-stages";

    @Override
    public String getIconFileName() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        return (cfg == null || cfg.hasDashboardAccess()) ? ICON_NAME : null;
    }

    @Override
    public String getDisplayName() {
        return "Fleet Stages";
    }

    @Override
    public String getUrlName() {
        return "fleet-stages";
    }

    public int getDefaultRunLimit() {
        return FleetStagesActionSupport.getDefaultRunLimit();
    }

    public int getParallelCollapseThreshold() {
        return FleetStagesActionSupport.getParallelCollapseThreshold();
    }

    public String getAssetVersion() {
        return FleetStagesActionSupport.getAssetVersion();
    }

    /**
     * Stapler sub-route for {@code /fleet-stages/api/...}.
     */
    public FleetStagesRestApi getApi() {
        Jenkins.get().checkPermission(Jenkins.READ);
        return new FleetStagesRestApi((AbstractFolder<?>) null);
    }
}
