package io.jenkins.plugins.fleetstages.model;

import net.sf.json.JSONNull;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.DataBoundConstructor;

/**
 * DTO representing a user's saved regex filter preset (FR-12).
 */
public class SavedFilterPresetDto {

    private String id;
    private String name;
    private String pattern;

    public SavedFilterPresetDto() {
    }

    @DataBoundConstructor
    public SavedFilterPresetDto(String id, String name, String pattern) {
        this.id = id;
        this.name = name;
        this.pattern = pattern;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPattern() { return pattern; }
    public void setPattern(String pattern) { this.pattern = pattern; }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("id", id != null ? id : JSONNull.getInstance());
        obj.put("name", name != null ? name : JSONNull.getInstance());
        obj.put("pattern", pattern != null ? pattern : JSONNull.getInstance());
        return obj;
    }
}
