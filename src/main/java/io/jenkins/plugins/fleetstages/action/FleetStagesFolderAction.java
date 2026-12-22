package io.jenkins.plugins.fleetstages.action;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.model.Action;
import hudson.model.Item;
import io.jenkins.plugins.fleetstages.api.FleetStagesRestApi;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import java.util.Objects;

/**
 * Folder-level sidebar action providing the Fleet Stages Subway SVG dashboard and REST API.
 */
public class FleetStagesFolderAction implements Action {

    private final AbstractFolder<?> folder;

    public FleetStagesFolderAction(AbstractFolder<?> folder) {
        this.folder = Objects.requireNonNull(folder, "folder must not be null");
    }

    @Override
    public String getIconFileName() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        boolean allowed = cfg == null || cfg.hasDashboardAccess();
        return (allowed && folder.hasPermission(Item.READ)) ? FleetStagesRootAction.ICON_NAME : null;
    }

    @Override
    public String getDisplayName() {
        return "Fleet Stages";
    }

    @Override
    public String getUrlName() {
        return "fleet-stages";
    }

    public AbstractFolder<?> getFolder() {
        return folder;
    }

    public String getFolderDisplayName() {
        return folder.getDisplayName();
    }

    public int getDefaultRunLimit() {
        return FleetStagesActionSupport.getDefaultRunLimit();
    }

    public int getParallelCollapseThreshold() {
        return FleetStagesActionSupport.getParallelCollapseThreshold();
    }

    public String getAssetVersion() {
        return FleetStagesActionSupport.getAssetVersion();
    }

    /**
     * Stapler sub-route for {@code /job/<folder>/fleet-stages/api/...}.
     */
    public FleetStagesRestApi getApi() {
        folder.checkPermission(Item.READ);
        return new FleetStagesRestApi(folder);
    }
}
