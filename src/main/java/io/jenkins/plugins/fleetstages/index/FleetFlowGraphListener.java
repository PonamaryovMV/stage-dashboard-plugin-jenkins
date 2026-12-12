package io.jenkins.plugins.fleetstages.index;

import hudson.Extension;
import hudson.model.Queue;
import java.io.IOException;
import org.jenkinsci.plugins.workflow.actions.ErrorAction;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.flow.FlowExecutionOwner;
import org.jenkinsci.plugins.workflow.flow.GraphListener;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Publishes stage-level {@link FlowNode} events to {@link FleetEventBus} for live SSE updates (FR-27).
 */
@Extension
public class FleetFlowGraphListener implements GraphListener {

    @Override
    public void onNewHead(FlowNode node) {
        if (node == null) {
            return;
        }
        boolean stageEvent = node instanceof BlockEndNode
                || node.getAction(LabelAction.class) != null
                || node.getAction(ErrorAction.class) != null;
        if (!stageEvent) {
            return;
        }
        FlowExecution execution = node.getExecution();
        FlowExecutionOwner owner = execution != null ? execution.getOwner() : null;
        if (owner == null) {
            return;
        }
        try {
            Queue.Executable exec = owner.getExecutable();
            if (exec instanceof WorkflowRun) {
                WorkflowRun run = (WorkflowRun) exec;
                if (run.getParent() != null) {
                    FleetEventBus.get().publish(run.getParent().getFullName());
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }
}
