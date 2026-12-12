package io.jenkins.plugins.fleetstages.api;

import hudson.model.User;
import io.jenkins.plugins.fleetstages.config.FleetStagesUserProperty;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.index.FleetEventBus.Subscription;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.SavedFilterPresetDto;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.servlet.ServletOutputStream;
import javax.servlet.http.HttpServletResponse;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.HttpResponse;

/**
 * Package-private helper for tag matching/collection and user filter presets (FR-23, FR-12).
 */
final class FleetPresetSupport {

    private FleetPresetSupport() {
    }

    static void collectAvailableTags(RunGraphDto dto, Set<String> out) {
        if (dto == null || dto.getTags().isEmpty()) {
            return;
        }
        for (Map.Entry<String, String> entry : dto.getTags().entrySet()) {
            out.add(entry.getKey() + ": " + entry.getValue());
        }
    }

    static boolean matchesTagFilter(RunGraphDto dto, String rawTag) {
        if (rawTag == null || rawTag.isBlank() || "ALL".equalsIgnoreCase(rawTag.trim())) {
            return true;
        }
        if (dto == null || dto.getTags().isEmpty()) {
            return false;
        }
        String trimmed = rawTag.trim();
        int colon = trimmed.indexOf(':');
        if (colon > 0) {
            String key = trimmed.substring(0, colon).trim();
            String val = trimmed.substring(colon + 1).trim();
            for (Map.Entry<String, String> entry : dto.getTags().entrySet()) {
                if (entry.getKey().equalsIgnoreCase(key) && entry.getValue().equalsIgnoreCase(val)) {
                    return true;
                }
            }
            return false;
        }
        for (String v : dto.getTags().values()) {
            if (v.equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        return false;
    }

    static HttpResponse getPresetsResponse() {
        User current = User.current();
        List<SavedFilterPresetDto> presets = Collections.emptyList();
        if (current != null) {
            FleetStagesUserProperty prop = current.getProperty(FleetStagesUserProperty.class);
            if (prop != null) {
                presets = prop.getSavedPresets();
            }
        }
        JSONObject obj = new JSONObject();
        obj.put("presets", toJsonArray(presets));
        return jsonResponse(HttpServletResponse.SC_OK, obj.toString());
    }

    static HttpResponse savePreset(String name, String pattern) {
        User current = User.current();
        if (current == null) {
            return jsonError(HttpServletResponse.SC_FORBIDDEN, "Authentication required");
        }
        if (name == null || name.isBlank() || pattern == null || pattern.isBlank()) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing name or pattern");
        }
        try {
            FleetStagesUserProperty prop = current.getProperty(FleetStagesUserProperty.class);
            if (prop == null) {
                prop = new FleetStagesUserProperty(true);
                current.addProperty(prop);
            }
            prop.addPreset(name, pattern);
            current.save();
            JSONObject obj = new JSONObject();
            obj.put("ok", true);
            obj.put("presets", toJsonArray(prop.getSavedPresets()));
            return jsonResponse(HttpServletResponse.SC_OK, obj.toString());
        } catch (IOException ex) {
            return jsonError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Failed to save preset");
        }
    }

    static HttpResponse deletePreset(String id) {
        User current = User.current();
        if (current == null) {
            return jsonError(HttpServletResponse.SC_FORBIDDEN, "Authentication required");
        }
        if (id == null || id.isBlank()) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing preset id");
        }
        try {
            FleetStagesUserProperty prop = current.getProperty(FleetStagesUserProperty.class);
            List<SavedFilterPresetDto> presets = Collections.emptyList();
            if (prop != null) {
                prop.deletePreset(id);
                current.save();
                presets = prop.getSavedPresets();
            }
            JSONObject obj = new JSONObject();
            obj.put("ok", true);
            obj.put("presets", toJsonArray(presets));
            return jsonResponse(HttpServletResponse.SC_OK, obj.toString());
        } catch (IOException ex) {
            return jsonError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Failed to delete preset");
        }
    }

    static HttpResponse okJson(boolean includeQueued) {
        JSONObject obj = new JSONObject();
        obj.put("ok", true);
        if (includeQueued) obj.put("queued", true);
        return jsonResponse(HttpServletResponse.SC_OK, obj.toString());
    }

    static HttpResponse jsonError(int status, String message) {
        JSONObject err = new JSONObject();
        err.put("error", message);
        return jsonResponse(status, err.toString());
    }

    static HttpResponse jsonResponse(int status, String jsonBody) {
        return (req, rsp, node) -> {
            rsp.setStatus(status);
            rsp.setCharacterEncoding("UTF-8");
            rsp.setContentType("application/json;charset=UTF-8");
            rsp.setHeader("Cache-Control", "no-store");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            rsp.setContentLength(bytes.length);
            rsp.getOutputStream().write(bytes);
        };
    }

    static HttpResponse streamEvents(String scopePrefix) {
        return (req, rsp, node) -> {
            rsp.setStatus(HttpServletResponse.SC_OK);
            rsp.setCharacterEncoding("UTF-8");
            rsp.setContentType("text/event-stream;charset=UTF-8");
            rsp.setHeader("Cache-Control", "no-cache, no-store");
            rsp.setHeader("X-Accel-Buffering", "no");

            ServletOutputStream out = rsp.getOutputStream();
            out.write(": connected\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            rsp.flushBuffer();

            long deadline = System.currentTimeMillis() + 120_000L;
            try (Subscription sub = FleetEventBus.get().subscribe()) {
                while (System.currentTimeMillis() < deadline && !Thread.currentThread().isInterrupted()) {
                    String ev = sub.poll(15, TimeUnit.SECONDS);
                    if (ev != null) {
                        if (matchesEventScope(scopePrefix, ev)) {
                            String msg = "event: update\ndata: {\"ts\":"
                                    + System.currentTimeMillis() + "}\n\n";
                            out.write(msg.getBytes(StandardCharsets.UTF_8));
                            out.flush();
                        }
                    } else {
                        out.write(": heartbeat\n\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // Client disconnected cleanly
            }
        };
    }

    private static boolean matchesEventScope(String scopePrefix, String eventScope) {
        if (scopePrefix == null || scopePrefix.isEmpty() || eventScope == null || eventScope.isEmpty()) {
            return true;
        }
        if (scopePrefix.endsWith("/")) {
            return eventScope.startsWith(scopePrefix);
        }
        return eventScope.equals(scopePrefix);
    }

    private static JSONArray toJsonArray(List<SavedFilterPresetDto> presets) {
        JSONArray arr = new JSONArray();
        for (SavedFilterPresetDto p : presets) {
            arr.add(p.toJson());
        }
        return arr;
    }
}
