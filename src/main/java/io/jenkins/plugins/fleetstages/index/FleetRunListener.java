package io.jenkins.plugins.fleetstages.index;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.TaskListener;
import hudson.model.listeners.RunListener;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Listens for {@link WorkflowRun} lifecycle events to keep {@link FleetRunIndex},
 * {@link GraphCache}, and {@link FleetEventBus} fresh in O(1).
 */
@Extension
public class FleetRunListener extends RunListener<WorkflowRun> {

    @Override
    public void onStarted(WorkflowRun run, TaskListener listener) {
        FleetRunIndex.get().onRunStarted(run);
        GraphCache.get().invalidate(FleetRunIndex.runKey(run));
        publishRun(run);
    }

    @Override
    public void onCompleted(WorkflowRun run, @NonNull TaskListener listener) {
        FleetRunIndex.get().onRunCompleted(run);
        GraphCache.get().invalidate(FleetRunIndex.runKey(run));
        publishRun(run);
    }

    @Override
    public void onFinalized(WorkflowRun run) {
        FleetRunIndex.get().onRunCompleted(run);
        GraphCache.get().invalidate(FleetRunIndex.runKey(run));
        publishRun(run);
    }

    @Override
    public void onDeleted(WorkflowRun run) {
        FleetRunIndex.get().onRunDeleted(run);
        GraphCache.get().invalidate(FleetRunIndex.runKey(run));
        publishRun(run);
    }

    private static void publishRun(WorkflowRun run) {
        if (run != null && run.getParent() != null) {
            FleetEventBus.get().publish(run.getParent().getFullName());
        }
    }
}
