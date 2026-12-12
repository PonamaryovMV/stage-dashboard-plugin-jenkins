package io.jenkins.plugins.fleetstages.action;

import hudson.model.Action;
import hudson.model.Item;
import io.jenkins.plugins.fleetstages.api.FleetStagesRestApi;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import java.util.Objects;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Job-level sidebar and main-panel action providing the Fleet Stages view for a single {@link WorkflowJob}.
 */
public class FleetStagesJobAction implements Action {

    private final WorkflowJob job;

    public FleetStagesJobAction(WorkflowJob job) {
        this.job = Objects.requireNonNull(job, "job must not be null");
    }

    @Override
    public String getIconFileName() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        boolean enabled = cfg == null || cfg.isEnableJobPageView();
        return (enabled && job.hasPermission(Item.READ)) ? "graph.png" : null;
    }

    @Override
    public String getDisplayName() {
        return "Fleet Stages";
    }

    @Override
    public String getUrlName() {
        return "fleet-stages";
    }

    public WorkflowJob getJob() {
        return job;
    }

    public String getJobDisplayName() {
        return job.getDisplayName();
    }

    public String getJobFullName() {
        return job.getFullName();
    }

    /**
     * Stapler sub-route for {@code /job/<job>/fleet-stages/api/...}.
     */
    public FleetStagesRestApi getApi() {
        job.checkPermission(Item.READ);
        return new FleetStagesRestApi(job);
    }
}
