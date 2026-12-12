package io.jenkins.plugins.fleetstages.model;

import hudson.model.InvisibleAction;
import java.io.Serializable;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * Pipeline {@link org.jenkinsci.plugins.workflow.graph.FlowNode} action storing a user-supplied
 * stage note emitted via {@code fleetNote(...)}.
 */
public class FleetStageNoteAction extends InvisibleAction implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String title;
    private final String text;
    private final String tone;
    private final long timestampMillis;

    public FleetStageNoteAction(String title, String text, String tone, long timestampMillis) {
        this.title = title;
        this.text = text;
        this.tone = normalizeTone(tone);
        this.timestampMillis = timestampMillis;
    }

    public String getTitle() {
        return title;
    }

    public String getText() {
        return text;
    }

    public String getTone() {
        return tone;
    }

    public long getTimestampMillis() {
        return timestampMillis;
    }

    public static String normalizeTone(String raw) {
        if (raw == null) {
            return "info";
        }
        String t = raw.trim().toLowerCase();
        if ("ok".equals(t) || "success".equals(t)) {
            return "ok";
        }
        if ("warn".equals(t) || "warning".equals(t)) {
            return "warn";
        }
        if ("error".equals(t) || "err".equals(t) || "fail".equals(t)) {
            return "error";
        }
        return "info";
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("title", title != null ? title : JSONNull.getInstance());
        obj.put("text", text != null ? text : "");
        obj.put("tone", tone != null ? tone : "info");
        return obj;
    }
}
