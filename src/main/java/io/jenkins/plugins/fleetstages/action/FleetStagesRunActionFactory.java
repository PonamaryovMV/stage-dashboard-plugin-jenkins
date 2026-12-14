package io.jenkins.plugins.fleetstages.action;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Action;
import hudson.model.Item;
import java.util.Collection;
import java.util.Collections;
import jenkins.model.TransientActionFactory;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Attaches {@link FleetStagesRunAction} to every {@link WorkflowRun} readable by the user.
 */
@Extension
public class FleetStagesRunActionFactory extends TransientActionFactory<WorkflowRun> {

    @Override
    public Class<WorkflowRun> type() {
        return WorkflowRun.class;
    }

    @NonNull
    @Override
    public Collection<? extends Action> createFor(@NonNull WorkflowRun target) {
        if (!target.hasPermission(Item.READ)) {
            return Collections.emptyList();
        }
        return Collections.singletonList(new FleetStagesRunAction(target));
    }
}
