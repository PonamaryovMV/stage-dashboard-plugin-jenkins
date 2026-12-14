package io.jenkins.plugins.fleetstages.api;

import hudson.model.Cause;
import hudson.model.User;
import io.jenkins.plugins.fleetstages.config.FleetStagesUserProperty;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.index.FleetEventBus.Subscription;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.SavedFilterPresetDto;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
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

    static List<String> parseTagTokens(String rawTag, String[] multiValues) {
        List<String> tokens = new ArrayList<>();
        if (multiValues != null && multiValues.length > 0) {
            for (String v : multiValues) {
                addSplitTokens(v, tokens);
            }
        } else {
            addSplitTokens(rawTag, tokens);
        }
        return tokens;
    }

    private static void addSplitTokens(String raw, List<String> out) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String part : raw.split("[,;]")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !"ALL".equalsIgnoreCase(trimmed)) {
                out.add(trimmed);
            }
        }
    }

    static boolean matchesTagFilter(RunGraphDto dto, String rawTag) {
        return matchesTagFilter(dto, parseTagTokens(rawTag, null), "or");
    }

    static boolean matchesTagFilter(RunGraphDto dto, List<String> tokens, String tagMode) {
        if (tokens == null || tokens.isEmpty()) {
            return true;
        }
        List<String> pos = new ArrayList<>();
        List<String> neg = new ArrayList<>();
        for (String t : tokens) {
            if (t == null) continue;
            String trimmed = t.trim();
            if (trimmed.isEmpty() || "ALL".equalsIgnoreCase(trimmed)) continue;
            if (trimmed.startsWith("!") || trimmed.startsWith("-")) {
                String body = trimmed.substring(1).trim();
                if (!body.isEmpty()) neg.add(body);
            } else {
                pos.add(trimmed);
            }
        }
        for (String n : neg) {
            if (matchesSingleTag(dto, n)) {
                return false;
            }
        }
        if (pos.isEmpty()) {
            return true;
        }
        if (dto == null || dto.getTags().isEmpty()) {
            return false;
        }
        boolean andMode = "and".equalsIgnoreCase(tagMode);
        if (andMode) {
            for (String p : pos) {
                if (!matchesSingleTag(dto, p)) return false;
            }
            return true;
        }
        for (String p : pos) {
            if (matchesSingleTag(dto, p)) return true;
        }
        return false;
    }

    private static boolean matchesSingleTag(RunGraphDto dto, String token) {
        if (dto == null || dto.getTags().isEmpty() || token == null || token.isBlank()) {
            return false;
        }
        String trimmed = token.trim();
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

    static List<String> extractExcludedTagTokensFromQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank() || rawQuery.trim().startsWith("regex:")) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (String tok : splitQueryTokens(rawQuery.trim())) {
            String lower = tok.toLowerCase(Locale.ROOT);
            if (lower.startsWith("-status:") || lower.startsWith("!status:")) {
                continue;
            }
            if (lower.startsWith("-tag:")) {
                String body = tok.substring(5).trim();
                if (!body.isEmpty()) out.add("!" + body);
            } else if (tok.startsWith("!")) {
                String body = tok.substring(1).trim();
                if (!body.isEmpty()) out.add("!" + body);
            }
        }
        return out;
    }

    private static List<String> splitQueryTokens(String input) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes && Character.isWhitespace(c)) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    static boolean isStartedByUser(List<? extends Cause> causes, String userId) {
        if (userId == null || userId.isBlank() || causes == null || causes.isEmpty()) {
            return false;
        }
        for (Cause cause : causes) {
            if (cause instanceof Cause.UserIdCause) {
                if (userId.equals(((Cause.UserIdCause) cause).getUserId())) {
                    return true;
                }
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
