package io.jenkins.plugins.fleetstages.service;

import hudson.EnvVars;
import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.ParameterValue;
import hudson.model.ParametersAction;
import hudson.model.TaskListener;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.support.actions.EnvironmentAction;

/**
 * Package-private helper extracting cause summary, Git metadata, Argo CD tags,
 * and {@code FLEET_TAG_*} tags without adding hard plugin dependencies.
 */
final class RunMetadataExtractor {

    private static final String BUILD_DATA_CLASS = "hudson.plugins.git.util.BuildData";
    private static final String TAG_PREFIX = "FLEET_TAG_";

    private RunMetadataExtractor() {
    }

    static String extractCauseSummary(List<Cause> causes) {
        if (causes == null || causes.isEmpty()) {
            return null;
        }
        return StageNodeSupport.sanitizeErrorSummary(causes.get(0).getShortDescription());
    }

    static RunEnvInfo extractEnvInfo(WorkflowRun run) {
        if (run == null) {
            return new RunEnvInfo(null, null, null, null, null, null, Map.of());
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
        Map<String, String> tags = new TreeMap<>();

        ParametersAction params = run.getAction(ParametersAction.class);
        if (params != null) {
            clusterName = readParamString(params, "FLEET_ARGOCD_CLUSTER");
            argoAppName = readParamString(params, "FLEET_ARGOCD_APP");
            argoChildApps = readParamString(params, "FLEET_ARGOCD_CHILD_APPS");
            argoStageName = readParamString(params, "FLEET_ARGOCD_STAGE");
            for (ParameterValue pv : params.getParameters()) {
                if (pv != null && pv.getName() != null && pv.getValue() != null) {
                    putTagIfPrefixed(tags, pv.getName(), String.valueOf(pv.getValue()));
                }
            }
        }

        try {
            EnvVars env = run.getEnvironment(TaskListener.NULL);
            if (env != null) {
                if (branch == null) branch = cleanBranch(firstNonBlank(env.get("GIT_BRANCH"), env.get("BRANCH_NAME")));
                if (commitShort == null) commitShort = shortenSha(env.get("GIT_COMMIT"));
                if (clusterName == null) clusterName = cleanText(env.get("FLEET_ARGOCD_CLUSTER"));
                if (argoAppName == null) argoAppName = cleanText(env.get("FLEET_ARGOCD_APP"));
                if (argoChildApps == null) argoChildApps = cleanText(env.get("FLEET_ARGOCD_CHILD_APPS"));
                if (argoStageName == null) argoStageName = cleanText(env.get("FLEET_ARGOCD_STAGE"));
                collectTagsFromMap(tags, env);
            }
        } catch (IOException | InterruptedException | RuntimeException ignored) {
            if (Thread.currentThread().isInterrupted()) Thread.currentThread().interrupt();
        }

        EnvironmentAction envAction = run.getAction(EnvironmentAction.class);
        if (envAction != null) {
            try {
                EnvVars actionEnv = envAction.getEnvironment();
                if (actionEnv != null) {
                    String aCluster = cleanText(actionEnv.get("FLEET_ARGOCD_CLUSTER"));
                    String aApp = cleanText(actionEnv.get("FLEET_ARGOCD_APP"));
                    String aChildApps = cleanText(actionEnv.get("FLEET_ARGOCD_CHILD_APPS"));
                    String aStage = cleanText(actionEnv.get("FLEET_ARGOCD_STAGE"));
                    if (aCluster != null) clusterName = aCluster;
                    if (aApp != null) argoAppName = aApp;
                    if (aChildApps != null) argoChildApps = aChildApps;
                    if (aStage != null) argoStageName = aStage;
                    if (branch == null) branch = cleanBranch(firstNonBlank(actionEnv.get("GIT_BRANCH"), actionEnv.get("BRANCH_NAME")));
                    if (commitShort == null) commitShort = shortenSha(actionEnv.get("GIT_COMMIT"));
                    collectTagsFromMap(tags, actionEnv);
                }
            } catch (IOException | InterruptedException | RuntimeException ignored) {
                if (Thread.currentThread().isInterrupted()) Thread.currentThread().interrupt();
            }
        }

        return new RunEnvInfo(branch, commitShort, clusterName, argoAppName, argoChildApps, argoStageName, tags);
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
        return (pv != null && pv.getValue() != null) ? cleanText(String.valueOf(pv.getValue())) : null;
    }

    private static RunEnvInfo readGitBuildDataViaReflection(Action action) {
        try {
            Object rev = action.getClass().getMethod("getLastBuiltRevision").invoke(action);
            if (rev == null) return new RunEnvInfo(null, null, null, null, null, null, Map.of());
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
            return new RunEnvInfo(branch, commitShort, null, null, null, null, Map.of());
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return new RunEnvInfo(null, null, null, null, null, null, Map.of());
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

    static final class RunEnvInfo {
        final String branch;
        final String commitShort;
        final String clusterName;
        final String argoAppName;
        final String argoChildApps;
        final String argoStageName;
        final Map<String, String> tags;

        private RunEnvInfo(
                String branch,
                String commitShort,
                String clusterName,
                String argoAppName,
                String argoChildApps,
                String argoStageName,
                Map<String, String> tags) {
            this.branch = branch;
            this.commitShort = commitShort;
            this.clusterName = clusterName;
            this.argoAppName = argoAppName;
            this.argoChildApps = argoChildApps;
            this.argoStageName = argoStageName;
            this.tags = tags;
        }
    }
}
