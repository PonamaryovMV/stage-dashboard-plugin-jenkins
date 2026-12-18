package io.jenkins.plugins.fleetstages.step;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.model.FleetStageNoteAction;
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
import org.kohsuke.stapler.DataBoundSetter;

/**
 * Pipeline step {@code fleetNote} that attaches a short status note directly
 * onto the enclosing stage {@link FlowNode} for display in the Fleet Stages graph.
 */
public class FleetNoteStep extends Step {

    private static final int MAX_TITLE_LEN = 48;
    private static final int MAX_TEXT_LEN = 140;

    private final String text;
    private String title;
    private String tone = "info";

    @DataBoundConstructor
    public FleetNoteStep(String text) {
        this.text = sanitize(text, MAX_TEXT_LEN);
    }

    public String getText() {
        return text;
    }

    public String getTitle() {
        return title;
    }

    @DataBoundSetter
    public void setTitle(String title) {
        this.title = sanitize(title, MAX_TITLE_LEN);
    }

    public String getTone() {
        return tone;
    }

    @DataBoundSetter
    public void setTone(String tone) {
        this.tone = FleetStageNoteAction.normalizeTone(tone);
    }

    @Override
    public StepExecution start(StepContext context) {
        return new Execution(context, this);
    }

    private static String sanitize(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen - 1) + "…" : cleaned;
    }

    private static final class Execution extends SynchronousStepExecution<Void> {
        private static final long serialVersionUID = 1L;
        private final transient FleetNoteStep step;

        Execution(StepContext context, FleetNoteStep step) {
            super(context);
            this.step = step;
        }

        @Override
        protected Void run() throws Exception {
            if (step.text == null && step.title == null) {
                return null;
            }
            FlowNode node = getContext().get(FlowNode.class);
            if (node == null) {
                return null;
            }
            FlowNode target = resolveEnclosingStageNode(node);
            target.addOrReplaceAction(new FleetStageNoteAction(
                    step.title, step.text, step.tone, System.currentTimeMillis()));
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
            return "fleetNote";
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Attach a note to the current Fleet Stages node";
        }
    }
}
