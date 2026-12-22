package io.jenkins.plugins.fleetstages.service;

import hudson.EnvVars;
import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.ParameterValue;
import hudson.model.ParametersAction;
import hudson.model.TaskListener;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jenkinsci.plugins.workflow.actions.ArgumentsAction;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.support.actions.EnvironmentAction;

/**
 * Package-private helper extracting cause summary, Git metadata, Argo CD tags,
 * and {@code FLEET_TAG_*} tags without adding hard plugin dependencies.
 */
public final class RunMetadataExtractor {

    private static final String BUILD_DATA_CLASS = "hudson.plugins.git.util.BuildData";
    private static final String ABSTRACT_TEST_ACTION_CLASS = "hudson.tasks.test.AbstractTestResultAction";
    private static final String JUNIT_TEST_ACTION_CLASS = "hudson.tasks.junit.TestResultAction";
    private static final String TAG_PREFIX = "FLEET_TAG_";

    private RunMetadataExtractor() {
    }

    static String extractCauseSummary(List<Cause> causes) {
        if (causes == null || causes.isEmpty()) {
            return null;
        }
        return StageNodeSupport.sanitizeErrorSummary(causes.get(0).getShortDescription());
    }

    /**
     * Extracts {@code FLEET_TAG_*} tags from run parameters and environment.
     */
    public static Map<String, String> extractTags(WorkflowRun run) {
        if (run == null) {
            return Map.of();
        }
        Map<String, String> tags = new TreeMap<>();
        collectTagsFromParams(tags, run.getAction(ParametersAction.class));
        collectTagsFromMap(tags, collectWithEnvMap(StageTreeExtractor.scanRunNodes(run)));
        EnvironmentAction envAction = run.getAction(EnvironmentAction.class);
        try {
            EnvVars env = envAction != null
                    ? envAction.getEnvironment()
                    : run.getEnvironment(TaskListener.NULL);
            if (env != null) {
                collectTagsFromMap(tags, env);
            }
        } catch (IOException | InterruptedException | RuntimeException ignored) {
            if (Thread.currentThread().isInterrupted()) Thread.currentThread().interrupt();
        }
        return tags;
    }

    static RunEnvInfo extractEnvInfo(WorkflowRun run) {
        return extractEnvInfo(run, StageTreeExtractor.scanRunNodes(run));
    }

    static RunEnvInfo extractEnvInfo(WorkflowRun run, List<FlowNode> flowNodes) {
        if (run == null) {
            return new RunEnvInfo(null, null, null, null, null, null, null, null, null, Map.of());
        }
        String branch = null;
        String commitShort = null;

        for (Action action : run.getAllActions()) {
            if (action != null && BUILD_DATA_CLASS.equals(action.getClass().getName())) {
                RunEnvInfo fromAction = readGitBuildDataViaReflection(action);
                branch = fromAction.branch;
                commitShort = fromAction.commitShort;
                if (branch != null || commitShort != null) break;
            }
        }

        String clusterName = null;
        String argoAppName = null;
        String argoChildApps = null;
        String argoStageName = null;
        String overrideBranch = null;
        String overrideCommit = null;
        String branchUrl = null;
        String commitUrl = null;
        String buildUser = null;
        Map<String, String> tags = new TreeMap<>();

        ParametersAction params = run.getAction(ParametersAction.class);
        if (params != null) {
            overrideBranch = cleanBranch(readParamString(params, "FLEET_GIT_BRANCH"));
            overrideCommit = shortenSha(readParamString(params, "FLEET_GIT_COMMIT"));
            branchUrl = sanitizeHttpUrl(readParamString(params, "FLEET_GIT_BRANCH_URL"));
            commitUrl = sanitizeHttpUrl(readParamString(params, "FLEET_GIT_COMMIT_URL"));
            buildUser = firstNonBlank(
                    readParamString(params, "FLEET_BUILD_USER"),
                    firstNonBlank(readParamString(params, "BUILD_USER"), readParamString(params, "BUILD_USER_ID")));
            clusterName = readParamString(params, "FLEET_ARGOCD_CLUSTER");
            argoAppName = readParamString(params, "FLEET_ARGOCD_APP");
            argoChildApps = readParamString(params, "FLEET_ARGOCD_CHILD_APPS");
            argoStageName = readParamString(params, "FLEET_ARGOCD_STAGE");
            collectTagsFromParams(tags, params);
        }

        EnvVars env = null;
        EnvironmentAction envAction = run.getAction(EnvironmentAction.class);
        try {
            env = envAction != null
                    ? envAction.getEnvironment()
                    : run.getEnvironment(TaskListener.NULL);
        } catch (IOException | InterruptedException | RuntimeException ignored) {
            if (Thread.currentThread().isInterrupted()) Thread.currentThread().interrupt();
        }

        Map<String, String> withEnv = collectWithEnvMap(flowNodes);
        for (Map<String, String> src : new Map[] { withEnv, env }) {
            if (src == null || src.isEmpty()) continue;
            String envBranch = cleanBranch(src.get("FLEET_GIT_BRANCH"));
            String envCommit = shortenSha(src.get("FLEET_GIT_COMMIT"));
            String envBranchUrl = sanitizeHttpUrl(src.get("FLEET_GIT_BRANCH_URL"));
            String envCommitUrl = sanitizeHttpUrl(src.get("FLEET_GIT_COMMIT_URL"));
            String envUser = firstNonBlank(
                    cleanText(src.get("FLEET_BUILD_USER")),
                    firstNonBlank(cleanText(src.get("BUILD_USER")), cleanText(src.get("BUILD_USER_ID"))));
            if (envBranch != null) overrideBranch = envBranch;
            if (envCommit != null) overrideCommit = envCommit;
            if (envBranchUrl != null) branchUrl = envBranchUrl;
            if (envCommitUrl != null) commitUrl = envCommitUrl;
            if (envUser != null) buildUser = envUser;
            if (branch == null) branch = cleanBranch(firstNonBlank(src.get("GIT_BRANCH"), src.get("BRANCH_NAME")));
            if (commitShort == null) commitShort = shortenSha(src.get("GIT_COMMIT"));
            String envCluster = cleanText(src.get("FLEET_ARGOCD_CLUSTER"));
            String envArgoApp = cleanText(src.get("FLEET_ARGOCD_APP"));
            String envArgoChildren = cleanText(src.get("FLEET_ARGOCD_CHILD_APPS"));
            String envArgoStage = cleanText(src.get("FLEET_ARGOCD_STAGE"));
            if (envCluster != null) clusterName = envCluster;
            if (envArgoApp != null) argoAppName = envArgoApp;
            if (envArgoChildren != null) argoChildApps = envArgoChildren;
            if (envArgoStage != null) argoStageName = envArgoStage;
            collectTagsFromMap(tags, src);
        }

        if (overrideBranch != null) branch = overrideBranch;
        if (overrideCommit != null) commitShort = overrideCommit;
        if (buildUser == null) {
            buildUser = extractBuildUserFromCauses(run.getCauses(), 0);
        } else {
            buildUser = StageNodeSupport.sanitizeErrorSummary(buildUser);
        }

        return new RunEnvInfo(
                branch, commitShort, branchUrl, commitUrl, buildUser,
                clusterName, argoAppName, argoChildApps, argoStageName, tags);
    }

    public static String extractBuildUserFromQueueItem(List<Cause> causes, ParametersAction params) {
        String fromParams = null;
        if (params != null) {
            fromParams = firstNonBlank(
                    readParamString(params, "FLEET_BUILD_USER"),
                    firstNonBlank(readParamString(params, "BUILD_USER"), readParamString(params, "BUILD_USER_ID")));
        }
        if (fromParams != null) {
            return StageNodeSupport.sanitizeErrorSummary(fromParams);
        }
        return extractBuildUserFromCauses(causes, 0);
    }

    static String extractBuildUserFromCauses(List<? extends Cause> causes, int depth) {
        if (causes == null || causes.isEmpty() || depth > 10) {
            return null;
        }
        for (Cause c : causes) {
            if (c instanceof Cause.UserIdCause) {
                Cause.UserIdCause uc = (Cause.UserIdCause) c;
                String name = firstNonBlank(cleanText(uc.getUserName()), cleanText(uc.getUserId()));
                if (name != null) {
                    return StageNodeSupport.sanitizeErrorSummary(name);
                }
            }
        }
        for (Cause c : causes) {
            if (c instanceof Cause.UpstreamCause) {
                String upstreamUser = extractBuildUserFromCauses(((Cause.UpstreamCause) c).getUpstreamCauses(), depth + 1);
                if (upstreamUser != null) {
                    return upstreamUser;
                }
            }
        }
        return null;
    }

    static Map<String, String> collectWithEnvMap(List<FlowNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (FlowNode node : nodes) {
            if (node == null || !"withEnv".equals(node.getDisplayFunctionName())) {
                continue;
            }
            Map<String, Object> args = ArgumentsAction.getFilteredArguments(node);
            if (args == null || args.isEmpty()) {
                continue;
            }
            Object overrides = args.get("overrides");
            if (overrides instanceof Collection<?>) {
                parseEnvOverrideCollection((Collection<?>) overrides, result);
            } else {
                for (Object val : args.values()) {
                    if (val instanceof Collection<?>) {
                        parseEnvOverrideCollection((Collection<?>) val, result);
                    }
                }
            }
        }
        return result;
    }

    static void parseEnvOverrideCollection(Collection<?> items, Map<String, String> target) {
        if (items == null) return;
        for (Object item : items) {
            if (!(item instanceof String)) {
                continue;
            }
            String entry = (String) item;
            int eq = entry.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String rawKey = entry.substring(0, eq).trim();
            int plus = rawKey.indexOf('+');
            String key = plus > 0 ? rawKey.substring(0, plus).trim() : rawKey;
            if (!key.isEmpty()) {
                target.put(key, entry.substring(eq + 1));
            }
        }
    }

    private static void collectTagsFromParams(Map<String, String> tags, ParametersAction params) {
        if (params == null) return;
        for (ParameterValue pv : params.getParameters()) {
            if (pv != null && !pv.isSensitive() && pv.getName() != null && pv.getValue() != null) {
                putTagIfPrefixed(tags, pv.getName(), String.valueOf(pv.getValue()));
            }
        }
    }

    private static void collectTagsFromMap(Map<String, String> tags, Map<String, String> source) {
        for (Map.Entry<String, String> entry : source.entrySet()) {
            putTagIfPrefixed(tags, entry.getKey(), entry.getValue());
        }
    }

    private static void putTagIfPrefixed(Map<String, String> tags, String key, String value) {
        if (key == null || !key.startsWith(TAG_PREFIX)) return;
        String tagKey = key.substring(TAG_PREFIX.length()).trim();
        String tagVal = cleanText(value);
        if (!tagKey.isEmpty() && tagVal != null) {
            tags.put(tagKey, tagVal);
        }
    }

    private static String readParamString(ParametersAction params, String name) {
        ParameterValue pv = params.getParameter(name);
        return (pv != null && !pv.isSensitive() && pv.getValue() != null) ? cleanText(String.valueOf(pv.getValue())) : null;
    }

    private static RunEnvInfo readGitBuildDataViaReflection(Action action) {
        try {
            Object rev = action.getClass().getMethod("getLastBuiltRevision").invoke(action);
            if (rev == null) return new RunEnvInfo(null, null, null, null, null, null, null, null, null, Map.of());
            Object shaObj = rev.getClass().getMethod("getSha1String").invoke(rev);
            String commitShort = shaObj instanceof String ? shortenSha((String) shaObj) : null;
            String branch = null;
            Object branchesObj = rev.getClass().getMethod("getBranches").invoke(rev);
            if (branchesObj instanceof Collection<?>) {
                for (Object b : (Collection<?>) branchesObj) {
                    if (b != null) {
                        Object nameObj = b.getClass().getMethod("getName").invoke(b);
                        if (nameObj instanceof String) {
                            branch = cleanBranch((String) nameObj);
                            if (branch != null) break;
                        }
                    }
                }
            }
            return new RunEnvInfo(branch, commitShort, null, null, null, null, null, null, null, Map.of());
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return new RunEnvInfo(null, null, null, null, null, null, null, null, null, Map.of());
        }
    }

    private static String cleanText(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String cleanBranch(String raw) {
        String trimmed = cleanText(raw);
        if (trimmed == null) return null;
        if (trimmed.startsWith("refs/remotes/origin/")) return trimmed.substring("refs/remotes/origin/".length());
        if (trimmed.startsWith("origin/")) return trimmed.substring("origin/".length());
        return trimmed;
    }

    /**
     * Strictly accepts only {@code http://} or {@code https://} URLs without control characters
     * or embedded whitespace. Returns {@code null} for null, blank, invalid, or unsafe schemes.
     */
    static String sanitizeHttpUrl(String raw) {
        String trimmed = cleanText(raw);
        if (trimmed == null) return null;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == 0x7F || Character.isISOControl(c) || Character.isWhitespace(c)) {
                return null;
            }
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isBlank()) {
                return null;
            }
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return null;
            }
            return trimmed;
        } catch (URISyntaxException ex) {
            return null;
        }
    }

    private static String shortenSha(String sha) {
        String trimmed = cleanText(sha);
        if (trimmed == null) return null;
        return trimmed.length() > 7 ? trimmed.substring(0, 7) : trimmed;
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        if (b != null && !b.isBlank()) return b;
        return null;
    }

    /**
     * Extracts aggregated JUnit/AbstractTestResultAction test counts via reflection without a hard junit dependency (#A52).
     */
    public static TestCounts extractTestSummary(WorkflowRun run) {
        return run != null ? extractTestSummary(run.getAllActions()) : null;
    }

    public static TestCounts extractTestSummary(List<? extends Action> actions) {
        if (actions == null || actions.isEmpty()) {
            return null;
        }
        int total = 0;
        int failed = 0;
        int skipped = 0;
        boolean found = false;
        for (Action action : actions) {
            if (action == null || !isTestResultAction(action.getClass())) {
                continue;
            }
            try {
                int t = ((Number) action.getClass().getMethod("getTotalCount").invoke(action)).intValue();
                int f = ((Number) action.getClass().getMethod("getFailCount").invoke(action)).intValue();
                int s = ((Number) action.getClass().getMethod("getSkipCount").invoke(action)).intValue();
                if (t > 0) {
                    total += t;
                    failed += Math.max(0, f);
                    skipped += Math.max(0, s);
                    found = true;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Non-standard test action; skip gracefully.
            }
        }
        return found && total > 0 ? new TestCounts(total, failed, skipped) : null;
    }

    private static boolean isTestResultAction(Class<?> clazz) {
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            String name = c.getName();
            if (ABSTRACT_TEST_ACTION_CLASS.equals(name) || JUNIT_TEST_ACTION_CLASS.equals(name)) {
                return true;
            }
        }
        return false;
    }

    public static final class TestCounts {
        public final int total;
        public final int failed;
        public final int skipped;

        public TestCounts(int total, int failed, int skipped) {
            this.total = Math.max(0, total);
            this.failed = Math.max(0, failed);
            this.skipped = Math.max(0, skipped);
        }
    }

    static final class RunEnvInfo {
        final String branch;
        final String commitShort;
        final String branchUrl;
        final String commitUrl;
        final String buildUser;
        final String clusterName;
        final String argoAppName;
        final String argoChildApps;
        final String argoStageName;
        final Map<String, String> tags;

        private RunEnvInfo(
                String branch,
                String commitShort,
                String branchUrl,
                String commitUrl,
                String buildUser,
                String clusterName,
                String argoAppName,
                String argoChildApps,
                String argoStageName,
                Map<String, String> tags) {
            this.branch = branch;
            this.commitShort = commitShort;
            this.branchUrl = branchUrl;
            this.commitUrl = commitUrl;
            this.buildUser = buildUser;
            this.clusterName = clusterName;
            this.argoAppName = argoAppName;
            this.argoChildApps = argoChildApps;
            this.argoStageName = argoStageName;
            this.tags = tags;
        }
    }
}
