package io.jenkins.plugins.fleetstages.action;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Action;
import hudson.model.Item;
import java.util.Collection;
import java.util.Collections;
import jenkins.model.TransientActionFactory;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Attaches {@link FleetStagesJobAction} to every {@link WorkflowJob} readable by the user.
 */
@Extension
public class FleetStagesJobActionFactory extends TransientActionFactory<WorkflowJob> {

    @Override
    public Class<WorkflowJob> type() {
        return WorkflowJob.class;
    }

    @NonNull
    @Override
    public Collection<? extends Action> createFor(@NonNull WorkflowJob target) {
        if (!target.hasPermission(Item.READ)) {
            return Collections.emptyList();
        }
        return Collections.singletonList(new FleetStagesJobAction(target));
    }
}
