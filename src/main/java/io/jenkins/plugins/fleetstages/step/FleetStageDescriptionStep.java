package io.jenkins.plugins.fleetstages.step;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.model.FleetStageDescriptionAction;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import org.jenkinsci.plugins.workflow.actions.LabelAction;
import org.jenkinsci.plugins.workflow.actions.ThreadNameAction;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousStepExecution;
import org.kohsuke.stapler.DataBoundConstructor;

/**
 * Pipeline step {@code fleet_stage_description} that attaches a human-readable explanation
 * of what the enclosing stage does, shown via a {@code ?} icon on the Fleet Stages graph (#A73).
 */
public class FleetStageDescriptionStep extends Step {

    public static final int MAX_DESCRIPTION_LEN = 400;

    private final String text;

    @DataBoundConstructor
    public FleetStageDescriptionStep(String text) {
        this.text = sanitize(text);
    }

    public String getText() {
        return text;
    }

    @Override
    public StepExecution start(StepContext context) {
        return new Execution(context, this);
    }

    public static String sanitize(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > MAX_DESCRIPTION_LEN
                ? cleaned.substring(0, MAX_DESCRIPTION_LEN - 1) + "…"
                : cleaned;
    }

    private static final class Execution extends SynchronousStepExecution<Void> {
        private static final long serialVersionUID = 1L;
        private final transient FleetStageDescriptionStep step;

        Execution(StepContext context, FleetStageDescriptionStep step) {
            super(context);
            this.step = step;
        }

        @Override
        protected Void run() throws Exception {
            if (step.text == null) {
                return null;
            }
            FlowNode node = getContext().get(FlowNode.class);
            if (node == null) {
                return null;
            }
            FlowNode target = resolveEnclosingStageNode(node);
            target.addOrReplaceAction(new FleetStageDescriptionAction(step.text));
            try {
                target.save();
            } catch (IOException ignored) {
                // Best-effort persistence; FlowExecution also flushes node actions on completion.
            }
            WorkflowRun run = getContext().get(WorkflowRun.class);
            if (run != null) {
                GraphCache.get().invalidate(FleetRunIndex.runKey(run));
                if (run.getParent() != null) {
                    FleetEventBus.get().publish(run.getParent().getFullName());
                }
            }
            return null;
        }

        private static FlowNode resolveEnclosingStageNode(FlowNode node) {
            for (BlockStartNode enc : node.getEnclosingBlocks()) {
                if (enc.getAction(LabelAction.class) != null
                        || enc.getAction(ThreadNameAction.class) != null) {
                    return enc;
                }
            }
            return node;
        }
    }

    @Extension
    public static class DescriptorImpl extends StepDescriptor {

        @Override
        public Set<? extends Class<?>> getRequiredContext() {
            return Collections.singleton(FlowNode.class);
        }

        @Override
        public String getFunctionName() {
            return "fleet_stage_description";
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Attach a description to the current Fleet Stages node";
        }
    }
}
