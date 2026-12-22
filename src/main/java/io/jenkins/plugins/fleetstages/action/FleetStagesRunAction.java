package io.jenkins.plugins.fleetstages.action;

import hudson.model.Action;
import hudson.model.Item;
import io.jenkins.plugins.fleetstages.api.FleetStagesRestApi;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import java.util.Objects;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Build-status-page action rendering the Fleet Stages graph on a single {@link WorkflowRun}.
 */
public class FleetStagesRunAction implements Action {

    private final WorkflowRun run;

    public FleetStagesRunAction(WorkflowRun run) {
        this.run = Objects.requireNonNull(run, "run must not be null");
    }

    @Override
    public String getIconFileName() {
        return null;
    }

    @Override
    public String getDisplayName() {
        return "Fleet Stages";
    }

    @Override
    public String getUrlName() {
        return "fleet-stages";
    }

    public boolean isEnabled() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        boolean globalEnabled = cfg == null || (cfg.isEnableRunPageView() && cfg.hasDashboardAccess());
        return globalEnabled && run.hasPermission(Item.READ);
    }

    public WorkflowRun getRun() {
        return run;
    }

    public String getJobFullName() {
        return run.getParent().getFullName();
    }

    public int getBuildNumber() {
        return run.getNumber();
    }

    public String getAssetVersion() {
        return FleetStagesActionSupport.getAssetVersion();
    }

    public int getParallelCollapseThreshold() {
        return FleetStagesActionSupport.getParallelCollapseThreshold();
    }

    /**
     * Stapler sub-route for {@code /job/<job>/<build>/fleet-stages/api/...}.
     */
    public FleetStagesRestApi getApi() {
        run.checkPermission(Item.READ);
        return new FleetStagesRestApi(run);
    }
}
