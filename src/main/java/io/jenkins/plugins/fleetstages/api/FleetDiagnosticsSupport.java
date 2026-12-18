package io.jenkins.plugins.fleetstages.api;

import hudson.PluginWrapper;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.service.ArgoCdService;
import io.jenkins.plugins.fleetstages.service.ArgoCdService.ClusterDiagnostic;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;
import javax.servlet.http.HttpServletResponse;
import jenkins.model.Jenkins;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.StaplerRequest;

/**
 * Self-diagnostics and internal plugin metrics support ({@code GET api/diagnostics}, #A65)
 * providing JSON (default) and Prometheus text exposition ({@code ?format=prometheus} or {@code Accept: text/plain}).
 */
public final class FleetDiagnosticsSupport {

    private static final int LATENCY_WINDOW = 256;
    private static final LongAdder RUNS_REQUESTS = new LongAdder();
    private static final LongAdder RUNS_NOT_MODIFIED = new LongAdder();
    private static final AtomicLong LATENCY_SEQ = new AtomicLong();
    private static final AtomicLongArray LATENCY_MICROS = new AtomicLongArray(LATENCY_WINDOW);

    private FleetDiagnosticsSupport() {
    }

    public static void recordRunsRequest(long durationNanos, boolean notModified) {
        RUNS_REQUESTS.increment();
        if (notModified) {
            RUNS_NOT_MODIFIED.increment();
        }
        long micros = Math.max(0L, durationNanos / 1_000L);
        int slot = (int) (LATENCY_SEQ.getAndIncrement() & (LATENCY_WINDOW - 1));
        LATENCY_MICROS.set(slot, micros);
    }

    public static void resetMetricsForTest() {
        RUNS_REQUESTS.reset();
        RUNS_NOT_MODIFIED.reset();
        LATENCY_SEQ.set(0L);
        for (int i = 0; i < LATENCY_WINDOW; i++) {
            LATENCY_MICROS.set(i, 0L);
        }
    }

    public static HttpResponse respond(String format, StaplerRequest req) {
        if (wantsPrometheus(format, req)) {
            String body = buildPrometheus();
            return (staplerReq, rsp, node) -> {
                rsp.setStatus(HttpServletResponse.SC_OK);
                rsp.setCharacterEncoding("UTF-8");
                rsp.setContentType("text/plain; version=0.0.4; charset=UTF-8");
                rsp.setHeader("Cache-Control", "no-store");
                rsp.setHeader("X-Content-Type-Options", "nosniff");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                rsp.setContentLength(bytes.length);
                rsp.getOutputStream().write(bytes);
            };
        }
        return FleetPresetSupport.jsonResponse(HttpServletResponse.SC_OK, buildJson().toString());
    }

    private static boolean wantsPrometheus(String format, StaplerRequest req) {
        if (format != null && !format.isBlank()) {
            String norm = format.trim().toLowerCase(Locale.ROOT);
            if ("prometheus".equals(norm) || "prom".equals(norm) || "text".equals(norm)) {
                return true;
            }
            if ("json".equals(norm)) {
                return false;
            }
        }
        if (req == null) {
            return false;
        }
        String accept = req.getHeader("Accept");
        if (accept == null || accept.isBlank()) {
            return false;
        }
        String lower = accept.toLowerCase(Locale.ROOT);
        return (lower.contains("text/plain") || lower.contains("application/openmetrics-text"))
                && !lower.contains("application/json");
    }

    public static JSONObject buildJson() {
        Runtime rt = Runtime.getRuntime();
        long totalHeap = rt.totalMemory();
        long usedHeap = Math.max(0L, totalHeap - rt.freeMemory());
        long maxHeap = rt.maxMemory();

        GraphCache gc = GraphCache.get();
        FleetRunIndex idx = FleetRunIndex.get();
        FleetEventBus bus = FleetEventBus.get();
        List<ClusterDiagnostic> clusters = ArgoCdService.getClusterDiagnostics();
        double[] p50p95 = computeLatencyPercentilesMs();

        JSONObject root = new JSONObject();
        root.put("timestamp", System.currentTimeMillis());
        root.put("pluginVersion", resolvePluginVersion());

        JSONObject jvm = new JSONObject();
        jvm.put("usedHeapBytes", usedHeap);
        jvm.put("totalHeapBytes", totalHeap);
        jvm.put("maxHeapBytes", maxHeap);
        root.put("jvm", jvm);

        JSONObject graphCache = new JSONObject();
        graphCache.put("completedSize", gc.completedSize());
        graphCache.put("maxCompletedEntries", gc.maxCompletedEntries());
        graphCache.put("activeSize", gc.activeSize());
        graphCache.put("inFlightSize", gc.inFlightSize());
        graphCache.put("hits", gc.hitCount());
        graphCache.put("misses", gc.missCount());
        root.put("graphCache", graphCache);

        JSONObject runIndex = new JSONObject();
        runIndex.put("warmedUp", idx.isWarmedUp());
        runIndex.put("folderBuffers", idx.folderBufferCount());
        runIndex.put("totalBufferedRuns", idx.totalBufferedEntries());
        runIndex.put("maxFolderOccupancy", idx.maxBufferOccupancy());
        runIndex.put("maxRunsPerFolder", idx.configuredFolderCapacity());
        runIndex.put("downstreamKeys", idx.downstreamIndexSize());
        root.put("runIndex", runIndex);

        JSONObject eventBus = new JSONObject();
        eventBus.put("revision", bus.currentRevision());
        eventBus.put("activeSseSubscribers", bus.subscriberCount());
        root.put("eventBus", eventBus);

        JSONObject argo = new JSONObject();
        argo.put("cacheSize", ArgoCdService.cacheSize());
        argo.put("maxCacheEntries", ArgoCdService.maxCacheEntries());
        argo.put("inFlight", ArgoCdService.inFlightCount());
        argo.put("hits", ArgoCdService.cacheHitCount());
        argo.put("misses", ArgoCdService.cacheMissCount());
        JSONArray clusterArr = new JSONArray();
        int openCircuits = 0;
        for (ClusterDiagnostic cd : clusters) {
            if (cd.isCircuitOpen()) {
                openCircuits++;
            }
            JSONObject item = new JSONObject();
            item.put("name", cd.getName());
            item.put("serverUrl", cd.getServerUrl());
            item.put("circuitOpen", cd.isCircuitOpen());
            item.put("openRemainingMs", cd.getOpenRemainingMs());
            clusterArr.add(item);
        }
        argo.put("openCircuits", openCircuits);
        argo.put("clusters", clusterArr);
        root.put("argoCd", argo);

        JSONObject rest = new JSONObject();
        rest.put("runsRequests", RUNS_REQUESTS.sum());
        rest.put("runsNotModified304", RUNS_NOT_MODIFIED.sum());
        rest.put("runsLatencyP50Ms", p50p95[0]);
        rest.put("runsLatencyP95Ms", p50p95[1]);
        root.put("restApi", rest);
        return root;
    }

    public static String buildPrometheus() {
        Runtime rt = Runtime.getRuntime();
        long usedHeap = Math.max(0L, rt.totalMemory() - rt.freeMemory());
        GraphCache gc = GraphCache.get();
        FleetRunIndex idx = FleetRunIndex.get();
        FleetEventBus bus = FleetEventBus.get();
        List<ClusterDiagnostic> clusters = ArgoCdService.getClusterDiagnostics();
        double[] p50p95 = computeLatencyPercentilesMs();

        StringBuilder sb = new StringBuilder(1024);
        appendMetric(sb, "fleet_stages_jvm_used_heap_bytes", "gauge", "JVM used heap bytes", usedHeap);
        appendMetric(sb, "fleet_stages_jvm_max_heap_bytes", "gauge", "JVM max heap bytes", rt.maxMemory());
        appendMetric(sb, "fleet_stages_graph_cache_completed_entries", "gauge", "Completed RunGraph LRU size", gc.completedSize());
        appendMetric(sb, "fleet_stages_graph_cache_max_entries", "gauge", "Completed RunGraph LRU capacity", gc.maxCompletedEntries());
        appendMetric(sb, "fleet_stages_graph_cache_active_entries", "gauge", "Active build micro-cache size", gc.activeSize());
        appendMetric(sb, "fleet_stages_graph_cache_hits_total", "counter", "GraphCache hits", gc.hitCount());
        appendMetric(sb, "fleet_stages_graph_cache_misses_total", "counter", "GraphCache misses", gc.missCount());
        appendMetric(sb, "fleet_stages_run_index_folders", "gauge", "Indexed folder ring buffers", idx.folderBufferCount());
        appendMetric(sb, "fleet_stages_run_index_entries", "gauge", "Total buffered RunRef entries", idx.totalBufferedEntries());
        appendMetric(sb, "fleet_stages_run_index_max_occupancy", "gauge", "Max folder ring buffer occupancy", idx.maxBufferOccupancy());
        appendMetric(sb, "fleet_stages_run_index_capacity", "gauge", "Configured maxRunsPerFolder", idx.configuredFolderCapacity());
        appendMetric(sb, "fleet_stages_sse_subscribers", "gauge", "Active SSE subscribers", bus.subscriberCount());
        appendMetric(sb, "fleet_stages_event_revision_total", "counter", "FleetEventBus monotonic revision", bus.currentRevision());
        appendMetric(sb, "fleet_stages_argocd_cache_entries", "gauge", "Argo CD status cache entries", ArgoCdService.cacheSize());
        appendMetric(sb, "fleet_stages_argocd_cache_hits_total", "counter", "Argo CD cache hits", ArgoCdService.cacheHitCount());
        appendMetric(sb, "fleet_stages_argocd_cache_misses_total", "counter", "Argo CD cache misses", ArgoCdService.cacheMissCount());
        appendMetric(sb, "fleet_stages_api_runs_requests_total", "counter", "Total GET api/runs requests", RUNS_REQUESTS.sum());
        appendMetric(sb, "fleet_stages_api_runs_not_modified_total", "counter", "HTTP 304 responses for GET api/runs", RUNS_NOT_MODIFIED.sum());
        sb.append("# HELP fleet_stages_api_runs_latency_ms GET api/runs latency percentiles in milliseconds\n");
        sb.append("# TYPE fleet_stages_api_runs_latency_ms gauge\n");
        sb.append(String.format(Locale.ROOT, "fleet_stages_api_runs_latency_ms{quantile=\"0.5\"} %.2f%n", p50p95[0]));
        sb.append(String.format(Locale.ROOT, "fleet_stages_api_runs_latency_ms{quantile=\"0.95\"} %.2f%n", p50p95[1]));
        sb.append("# HELP fleet_stages_argocd_circuit_open Argo CD cluster circuit breaker state (1=open, 0=closed)\n");
        sb.append("# TYPE fleet_stages_argocd_circuit_open gauge\n");
        for (ClusterDiagnostic cd : clusters) {
            sb.append("fleet_stages_argocd_circuit_open{cluster=\"")
                    .append(escapeLabel(cd.getName()))
                    .append("\",url=\"")
                    .append(escapeLabel(cd.getServerUrl()))
                    .append("\"} ")
                    .append(cd.isCircuitOpen() ? 1 : 0)
                    .append('\n');
        }
        return sb.toString();
    }

    public static String buildAdminSummary() {
        Runtime rt = Runtime.getRuntime();
        long usedMb = Math.max(0L, rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long maxMb = rt.maxMemory() / (1024L * 1024L);
        GraphCache gc = GraphCache.get();
        FleetRunIndex idx = FleetRunIndex.get();
        List<ClusterDiagnostic> clusters = ArgoCdService.getClusterDiagnostics();
        long openCircuits = clusters.stream().filter(ClusterDiagnostic::isCircuitOpen).count();
        double[] p50p95 = computeLatencyPercentilesMs();
        return String.format(
                Locale.ROOT,
                "GraphCache: %d/%d (hits %d, misses %d) · RunIndex: %d folders, %d runs (max %d/%d) · SSE: %d · Argo CD circuits open: %d/%d · api/runs p50/p95: %.1f/%.1f ms · Heap: %d/%d MB",
                gc.completedSize(), gc.maxCompletedEntries(), gc.hitCount(), gc.missCount(),
                idx.folderBufferCount(), idx.totalBufferedEntries(), idx.maxBufferOccupancy(), idx.configuredFolderCapacity(),
                FleetEventBus.get().subscriberCount(),
                openCircuits, clusters.size(),
                p50p95[0], p50p95[1],
                usedMb, maxMb);
    }

    private static double[] computeLatencyPercentilesMs() {
        int count = (int) Math.min(LATENCY_SEQ.get(), LATENCY_WINDOW);
        if (count <= 0) {
            return new double[] {0.0, 0.0};
        }
        long[] sample = new long[count];
        for (int i = 0; i < count; i++) {
            sample[i] = LATENCY_MICROS.get(i);
        }
        Arrays.sort(sample);
        double p50 = Math.round(sample[(count - 1) * 50 / 100] / 10.0) / 100.0;
        double p95 = Math.round(sample[(count - 1) * 95 / 100] / 10.0) / 100.0;
        return new double[] {p50, p95};
    }

    private static void appendMetric(StringBuilder sb, String name, String type, String help, long value) {
        sb.append("# HELP ").append(name).append(' ').append(help).append('\n');
        sb.append("# TYPE ").append(name).append(' ').append(type).append('\n');
        sb.append(name).append(' ').append(value).append('\n');
    }

    private static String escapeLabel(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    private static String resolvePluginVersion() {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins != null && jenkins.getPluginManager() != null) {
            PluginWrapper pw = jenkins.getPluginManager().getPlugin("fleet-stages");
            if (pw != null && pw.getVersion() != null) {
                return pw.getVersion();
            }
        }
        return "dev";
    }
}
