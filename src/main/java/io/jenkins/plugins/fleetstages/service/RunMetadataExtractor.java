package io.jenkins.plugins.fleetstages.service;

import hudson.EnvVars;
import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.TaskListener;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Package-private helper extracting cause summary and optional Git branch/commit metadata
 * without adding a hard plugin dependency on the git plugin.
 */
final class RunMetadataExtractor {

    private static final String BUILD_DATA_CLASS = "hudson.plugins.git.util.BuildData";

    private RunMetadataExtractor() {
    }

    static String extractCauseSummary(List<Cause> causes) {
        if (causes == null || causes.isEmpty()) {
            return null;
        }
        return StageNodeSupport.sanitizeErrorSummary(causes.get(0).getShortDescription());
    }

    static GitInfo extractGitInfo(WorkflowRun run) {
        if (run == null) {
            return new GitInfo(null, null);
        }
        String branch = null;
        String commitShort = null;

        for (Action action : run.getAllActions()) {
            if (action != null && BUILD_DATA_CLASS.equals(action.getClass().getName())) {
                GitInfo fromAction = readGitBuildDataViaReflection(action);
                branch = fromAction.branch;
                commitShort = fromAction.commitShort;
                if (branch != null || commitShort != null) {
                    break;
                }
            }
        }

        if (branch == null || commitShort == null) {
            try {
                EnvVars env = run.getEnvironment(TaskListener.NULL);
                if (branch == null) {
                    branch = cleanBranch(firstNonBlank(env.get("GIT_BRANCH"), env.get("BRANCH_NAME")));
                }
                if (commitShort == null) {
                    commitShort = shortenSha(env.get("GIT_COMMIT"));
                }
            } catch (IOException | InterruptedException | RuntimeException ignored) {
                if (Thread.currentThread().isInterrupted()) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return new GitInfo(branch, commitShort);
    }

    private static GitInfo readGitBuildDataViaReflection(Action action) {
        try {
            Object rev = action.getClass().getMethod("getLastBuiltRevision").invoke(action);
            if (rev == null) {
                return new GitInfo(null, null);
            }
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
                            if (branch != null) {
                                break;
                            }
                        }
                    }
                }
            }
            return new GitInfo(branch, commitShort);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return new GitInfo(null, null);
        }
    }

    private static String cleanBranch(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("refs/remotes/origin/")) {
            return trimmed.substring("refs/remotes/origin/".length());
        }
        if (trimmed.startsWith("origin/")) {
            return trimmed.substring("origin/".length());
        }
        return trimmed;
    }

    private static String shortenSha(String sha) {
        if (sha == null || sha.isBlank()) {
            return null;
        }
        String trimmed = sha.trim();
        return trimmed.length() > 7 ? trimmed.substring(0, 7) : trimmed;
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        if (b != null && !b.isBlank()) return b;
        return null;
    }

    static final class GitInfo {
        final String branch;
        final String commitShort;

        private GitInfo(String branch, String commitShort) {
            this.branch = branch;
            this.commitShort = commitShort;
        }
    }
}
