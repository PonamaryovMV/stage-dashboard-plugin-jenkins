package io.jenkins.plugins.fleetstages.index;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.Extension;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.listeners.ItemListener;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Keeps {@link FleetRunIndex}, {@link GraphCache}, and {@link FleetEventBus} synchronized
 * when folders or pipeline jobs are deleted, renamed, or moved (#A10).
 */
@Extension
public class FleetItemListener extends ItemListener {

    @Override
    public void onDeleted(Item item) {
        if (isTrackedItem(item)) {
            FleetRunIndex.get().onItemDeleted(item);
            FleetEventBus.get().publish(item.getFullName());
        }
    }

    @Override
    public void onRenamed(Item item, String oldName, String newName) {
        if (isTrackedItem(item)) {
            String oldFullName = computeOldFullName(item, oldName);
            FleetRunIndex.get().onItemMovedOrRenamed(item, oldFullName);
            FleetEventBus.get().publish(item.getFullName());
        }
    }

    @Override
    public void onLocationChanged(Item item, String oldFullName, String newFullName) {
        if (isTrackedItem(item)) {
            FleetRunIndex.get().onItemMovedOrRenamed(item, oldFullName);
            FleetEventBus.get().publish(newFullName != null ? newFullName : item.getFullName());
        }
    }

    private static boolean isTrackedItem(Item item) {
        return item instanceof WorkflowJob || item instanceof AbstractFolder<?>;
    }

    private static String computeOldFullName(Item item, String oldName) {
        if (oldName == null || oldName.isBlank()) {
            return "";
        }
        ItemGroup<?> parent = item.getParent();
        String parentFullName = parent != null ? parent.getFullName() : "";
        return (parentFullName == null || parentFullName.isEmpty())
                ? oldName
                : parentFullName + "/" + oldName;
    }
}
