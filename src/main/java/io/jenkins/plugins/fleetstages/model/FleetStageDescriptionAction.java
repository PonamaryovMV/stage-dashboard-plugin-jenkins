package io.jenkins.plugins.fleetstages.model;

import hudson.model.InvisibleAction;
import java.io.Serializable;

/**
 * Pipeline {@link org.jenkinsci.plugins.workflow.graph.FlowNode} action storing a human-readable
 * stage description emitted via {@code fleet_stage_description(...)} (#A73).
 */
public class FleetStageDescriptionAction extends InvisibleAction implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String description;

    public FleetStageDescriptionAction(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
