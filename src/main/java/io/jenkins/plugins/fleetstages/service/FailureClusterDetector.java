package io.jenkins.plugins.fleetstages.service;

import io.jenkins.plugins.fleetstages.model.DownstreamRunDto;
import io.jenkins.plugins.fleetstages.model.FailureClusterDto;
import io.jenkins.plugins.fleetstages.model.ParallelBranchDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Detects recurring failure clusters across multiple runs/apps by normalizing stage errors (FR-09).
 */
public final class FailureClusterDetector {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern ISO_TIMESTAMP_PATTERN = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?");
    private static final Pattern TIME_PATTERN = Pattern.compile(
            "\\b\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\b");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+");
    private static final Pattern PORT_PATTERN = Pattern.compile(":\\d+\\b");
    private static final Pattern DIGITS_PATTERN = Pattern.compile("\\d+");
    private static final Set<String> PROBLEM_STATUSES = Set.of("FAILED", "UNSTABLE", "ABORTED");
    private static final int MAX_TRAVERSAL_DEPTH = 5;

    private FailureClusterDetector() {
    }

    /**
     * Normalizes volatile tokens (UUIDs, timestamps, URLs/ports, digits) from an error summary.
     */
    public static String normalizeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.replace('\r', ' ').replace('\n', ' ').trim();
        text = UUID_PATTERN.matcher(text).replaceAll("<UUID>");
        text = ISO_TIMESTAMP_PATTERN.matcher(text).replaceAll("<TIME>");
        text = TIME_PATTERN.matcher(text).replaceAll("<TIME>");
        text = URL_PATTERN.matcher(text).replaceAll("<URL>");
        text = PORT_PATTERN.matcher(text).replaceAll(":<PORT>");
        text = DIGITS_PATTERN.matcher(text).replaceAll("<N>");
        text = text.replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * Groups failing/unstable/aborted runs by {@code stageName + "|" + normalizedError}
     * and returns clusters with {@code count >= 2}, sorted by count descending.
     */
    public static List<FailureClusterDto> detect(List<RunGraphDto> runs) {
        if (runs == null || runs.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, ClusterAccumulator> groups = new LinkedHashMap<>();

        for (RunGraphDto run : runs) {
            if (run == null || !PROBLEM_STATUSES.contains(run.getStatus())) {
                continue;
            }
            String app = run.getApp() != null && !run.getApp().isBlank()
                    ? run.getApp() : run.getJobFullName();
            Set<String> seenInRun = new HashSet<>();
            collectProblemStages(run.getStages(), app, null, 0, seenInRun, groups);
        }

        List<FailureClusterDto> result = new ArrayList<>();
        for (ClusterAccumulator acc : groups.values()) {
            if (acc.count >= 2) {
                List<String> appsList = new ArrayList<>(acc.apps);
                String regexQuery = "regex:(" + appsList.stream()
                        .map(FailureClusterDetector::escapeRegexLiteral)
                        .collect(Collectors.joining("|")) + ")";
                // #A4: If regex exceeds QueueRunCollector's 256-char limit (e.g. >25 apps),
                // emit an exact apps: list so SearchMatcher matches all affected apps in O(1).
                String filterQuery = regexQuery.length() <= "regex:".length() + 256
                        ? regexQuery
                        : "apps:" + String.join(",", appsList);
                result.add(new FailureClusterDto(
                        acc.stageName, acc.normalizedError, acc.count, appsList, filterQuery));
            }
        }

        result.sort(Comparator
                .comparingInt(FailureClusterDto::getCount).reversed()
                .thenComparing(FailureClusterDto::getStageName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static void collectProblemStages(
            List<StageNodeDto> stages,
            String app,
            String downstreamPrefix,
            int depth,
            Set<String> seenInRun,
            Map<String, ClusterAccumulator> groups) {
        if (stages == null || stages.isEmpty() || depth > MAX_TRAVERSAL_DEPTH) {
            return;
        }
        for (StageNodeDto stage : stages) {
            if (stage == null) {
                continue;
            }
            if (PROBLEM_STATUSES.contains(stage.getStatus())) {
                String normalized = normalizeError(stage.getErrorSummary());
                if (normalized != null && stage.getName() != null) {
                    String displayStage = downstreamPrefix != null
                            ? downstreamPrefix + " / " + stage.getName()
                            : stage.getName();
                    String key = displayStage + "|" + normalized;
                    if (seenInRun.add(key)) {
                        ClusterAccumulator acc = groups.computeIfAbsent(
                                key, k -> new ClusterAccumulator(displayStage, normalized));
                        acc.count++;
                        if (app != null && !app.isBlank()) {
                            acc.apps.add(app);
                        }
                    }
                }
            }
            for (ParallelBranchDto branch : stage.getParallelBranches()) {
                collectProblemStages(branch.getStages(), app, downstreamPrefix, depth + 1, seenInRun, groups);
            }
            for (DownstreamRunDto ds : stage.getDownstream()) {
                if (ds == null || ds.isRestricted() || !PROBLEM_STATUSES.contains(ds.getStatus())) {
                    continue;
                }
                String dsLabel = (ds.getDisplayName() != null && !ds.getDisplayName().isBlank())
                        ? ds.getDisplayName()
                        : ds.getJobFullName();
                String nextPrefix = (dsLabel != null && !dsLabel.isBlank())
                        ? (downstreamPrefix != null ? downstreamPrefix + " / " + dsLabel : dsLabel)
                        : downstreamPrefix;
                collectProblemStages(ds.getStages(), app, nextPrefix, depth + 1, seenInRun, groups);
            }
        }
    }

    private static String escapeRegexLiteral(String value) {
        return value.replaceAll("([\\\\.^$|?*+()\\[\\]{}])", "\\\\$1");
    }

    private static final class ClusterAccumulator {
        private final String stageName;
        private final String normalizedError;
        private int count;
        private final Set<String> apps = new LinkedHashSet<>();

        private ClusterAccumulator(String stageName, String normalizedError) {
            this.stageName = stageName;
            this.normalizedError = normalizedError;
        }
    }
}
