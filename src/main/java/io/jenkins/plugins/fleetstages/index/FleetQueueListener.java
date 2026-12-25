package io.jenkins.plugins.fleetstages.index;

import hudson.Extension;
import hudson.model.Queue;
import hudson.model.queue.QueueListener;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Listens for Jenkins queue transitions on {@link WorkflowJob} tasks so {@link FleetEventBus}
 * increments its revision on queue enter/leave without polling {@code jenkins.getQueue().getItems()} (#A9).
 */
@Extension
public class FleetQueueListener extends QueueListener {

    @Override
    public void onEnterWaiting(Queue.WaitingItem wi) {
        publishIfWorkflowJob(wi != null ? wi.task : null);
    }

    @Override
    public void onEnterBuildable(Queue.BuildableItem bi) {
        publishIfWorkflowJob(bi != null ? bi.task : null);
    }

    @Override
    public void onLeft(Queue.LeftItem li) {
        publishIfWorkflowJob(li != null ? li.task : null);
    }

    private static void publishIfWorkflowJob(Queue.Task task) {
        if (task instanceof WorkflowJob) {
            FleetEventBus.get().publish(((WorkflowJob) task).getFullName());
        } else if (task != null) {
            Queue.Task owner = task.getOwnerTask();
            if (owner instanceof WorkflowJob) {
                String fullName = ((WorkflowJob) owner).getFullName();
                GraphCache.get().invalidateByPrefix(fullName + "#");
                FleetEventBus.get().publish(fullName);
            }
        }
    }
}
