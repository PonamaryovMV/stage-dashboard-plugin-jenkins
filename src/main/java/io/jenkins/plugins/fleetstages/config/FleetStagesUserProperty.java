package io.jenkins.plugins.fleetstages.config;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Descriptor.FormException;
import hudson.model.User;
import hudson.model.UserProperty;
import hudson.model.UserPropertyDescriptor;
import io.jenkins.plugins.fleetstages.model.SavedFilterPresetDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.StaplerRequest;

/**
 * Per-user appearance and saved filter presets preference (FR-21, FR-12).
 */
public class FleetStagesUserProperty extends UserProperty {

    private boolean showOnJobPage;
    private List<SavedFilterPresetDto> savedPresets = new ArrayList<>();

    public FleetStagesUserProperty() {
        this(true);
    }

    @DataBoundConstructor
    public FleetStagesUserProperty(boolean showOnJobPage) {
        this.showOnJobPage = showOnJobPage;
    }

    public boolean isShowOnJobPage() {
        return showOnJobPage;
    }

    public void setShowOnJobPage(boolean showOnJobPage) {
        this.showOnJobPage = showOnJobPage;
    }

    public synchronized List<SavedFilterPresetDto> getSavedPresets() {
        return savedPresets != null
                ? Collections.unmodifiableList(new ArrayList<>(savedPresets))
                : Collections.emptyList();
    }

    public synchronized void setSavedPresets(List<SavedFilterPresetDto> savedPresets) {
        this.savedPresets = savedPresets != null ? new ArrayList<>(savedPresets) : new ArrayList<>();
    }

    public synchronized SavedFilterPresetDto addPreset(String name, String pattern) {
        if (savedPresets == null) {
            savedPresets = new ArrayList<>();
        }
        String id = UUID.randomUUID().toString().substring(0, 8);
        SavedFilterPresetDto preset = new SavedFilterPresetDto(
                id,
                name != null ? name.trim() : "",
                pattern != null ? pattern.trim() : "");
        savedPresets.add(preset);
        return preset;
    }

    public synchronized boolean deletePreset(String id) {
        if (savedPresets == null || id == null || id.isBlank()) {
            return false;
        }
        return savedPresets.removeIf(p -> p != null && id.equals(p.getId()));
    }

    @Override
    public UserProperty reconfigure(StaplerRequest req, JSONObject form) throws FormException {
        boolean show = form == null || form.optBoolean("showOnJobPage", true);
        FleetStagesUserProperty updated = new FleetStagesUserProperty(show);
        updated.setSavedPresets(getSavedPresets());
        return updated;
    }

    /**
     * Returns {@code true} if the current authenticated user has not disabled job-page Fleet Stages.
     */
    public static boolean isEnabledForCurrentUser() {
        if (Jenkins.getInstanceOrNull() == null) {
            return true;
        }
        User current = User.current();
        if (current == null) {
            return true;
        }
        FleetStagesUserProperty prop = current.getProperty(FleetStagesUserProperty.class);
        return prop == null || prop.isShowOnJobPage();
    }

    @Extension
    @Symbol("fleetStages")
    public static final class DescriptorImpl extends UserPropertyDescriptor {

        @Override
        @NonNull
        public String getDisplayName() {
            return "Fleet Stages";
        }

        @Override
        public UserProperty newInstance(@CheckForNull User user) {
            return new FleetStagesUserProperty(true);
        }

        @Override
        public UserProperty newInstance(@CheckForNull StaplerRequest req, @NonNull JSONObject formData)
                throws FormException {
            if (req != null) {
                return req.bindJSON(FleetStagesUserProperty.class, formData);
            }
            boolean show = !formData.has("showOnJobPage") || formData.getBoolean("showOnJobPage");
            return new FleetStagesUserProperty(show);
        }
    }
}
