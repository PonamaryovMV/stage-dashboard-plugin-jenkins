package io.jenkins.plugins.fleetstages.action;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Action;
import hudson.model.Item;
import java.util.Collection;
import java.util.Collections;
import jenkins.model.TransientActionFactory;

/**
 * Attaches {@link FleetStagesFolderAction} to every {@link AbstractFolder} readable by the user.
 */
@Extension
public class FleetStagesFolderActionFactory extends TransientActionFactory<AbstractFolder> {

    @Override
    public Class<AbstractFolder> type() {
        return AbstractFolder.class;
    }

    @NonNull
    @Override
    public Collection<? extends Action> createFor(@NonNull AbstractFolder target) {
        if (!target.hasPermission(Item.READ)) {
            return Collections.emptyList();
        }
        return Collections.singletonList(new FleetStagesFolderAction(target));
    }
}
