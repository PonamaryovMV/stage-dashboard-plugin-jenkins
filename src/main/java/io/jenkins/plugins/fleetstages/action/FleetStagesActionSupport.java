package io.jenkins.plugins.fleetstages.action;

import hudson.PluginWrapper;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import jenkins.model.Jenkins;

/**
 * Shared helpers for Fleet Stages UI actions (configuration defaults and static asset cache-busting #A23).
 */
final class FleetStagesActionSupport {

    private static final String PLUGIN_SHORT_NAME = "fleet-stages";
    private static final long LOADED_EPOCH_SEC = System.currentTimeMillis() / 1000L;

    private FleetStagesActionSupport() {
    }

    static int getDefaultRunLimit() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        return cfg != null ? cfg.getDefaultRunLimit() : 5;
    }

    static int getParallelCollapseThreshold() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        return cfg != null ? cfg.getParallelCollapseThreshold() : 6;
    }

    static String getAssetVersion() {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins != null) {
            PluginWrapper plugin = jenkins.getPluginManager().getPlugin(PLUGIN_SHORT_NAME);
            if (plugin != null && plugin.getVersion() != null && !plugin.getVersion().isBlank()) {
                return plugin.getVersion().replaceAll("[^A-Za-z0-9._-]", "_") + "-" + LOADED_EPOCH_SEC;
            }
        }
        return "dev-" + LOADED_EPOCH_SEC;
    }
}
