package io.jenkins.plugins.fleetstages.action;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.Extension;
import hudson.model.RootAction;
import io.jenkins.plugins.fleetstages.api.FleetStagesRestApi;
import jenkins.model.Jenkins;

/**
 * Global left-sidebar action providing a root-level Fleet Stages view across all readable folders.
 */
@Extension
public class FleetStagesRootAction implements RootAction {

    @Override
    public String getIconFileName() {
        return "graph.png";
    }

    @Override
    public String getDisplayName() {
        return "Fleet Stages";
    }

    @Override
    public String getUrlName() {
        return "fleet-stages";
    }

    /**
     * Stapler sub-route for {@code /fleet-stages/api/...}.
     */
    public FleetStagesRestApi getApi() {
        Jenkins.get().checkPermission(Jenkins.READ);
        return new FleetStagesRestApi((AbstractFolder<?>) null);
    }
}
