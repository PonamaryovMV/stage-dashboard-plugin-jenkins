package io.jenkins.plugins.fleetstages.service;

import hudson.model.Result;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Compares two pipeline runs (e.g. target build vs Last Success or Previous Build)
 * producing stage-by-stage status/duration diffs and Git/test metadata deltas (#A50).
 */
public final class RunCompareService {

    private static final int MAX_BASELINE_SCAN = 50;
    private static final Set<String> PROBLEM_STATUSES = Set.of("FAILED", "UNSTABLE", "ABORTED");
    private static final long MIN_SIGNIFICANT_DELTA_MS = 2000L;
    private static final int MIN_SIGNIFICANT_DELTA_PCT = 20;

    private RunCompareService() {
    }

    /**
     * Resolves the baseline run to compare {@code target} against.
     */
    public static WorkflowRun resolveBaseline(
            WorkflowJob job, WorkflowRun target, Integer baseBuild, String mode) {
        if (job == null || target == null) {
            return null;
        }
        if (baseBuild != null && baseBuild > 0) {
            WorkflowRun explicit = job.getBuildByNumber(baseBuild);
            return (explicit != null && explicit.getNumber() != target.getNumber()) ? explicit : null;
        }
        if ("previous".equalsIgnoreCase(mode)) {
            return target.getPreviousBuild();
        }
        WorkflowRun cursor = target.getPreviousBuild();
        int scanned = 0;
        while (cursor != null && scanned < MAX_BASELINE_SCAN) {
            if (!cursor.isBuilding() && Result.SUCCESS.equals(cursor.getResult())) {
                return cursor;
            }
            cursor = cursor.getPreviousBuild();
            scanned++;
        }
        WorkflowRun lastSuccess = job.getLastSuccessfulBuild();
        if (lastSuccess != null && lastSuccess.getNumber() != target.getNumber()) {
            return lastSuccess;
        }
        return null;
    }

    /**
     * Produces a JSON comparison payload between {@code target} and {@code base} (which may be {@code null}).
     */
    public static JSONObject compare(RunGraphDto target, RunGraphDto base, String mode) {
        JSONObject out = new JSONObject();
        out.put("mode", "previous".equalsIgnoreCase(mode) ? "previous" : "lastSuccess");
        out.put("target", runMetaJson(target));
        out.put("base", base != null ? runMetaJson(base) : JSONNull.getInstance());

        if (target == null || base == null) {
            out.put("durationDeltaMillis", 0L);
            out.put("commitChanged", false);
            out.put("branchChanged", false);
            out.put("stages", new JSONArray());
            out.put("summary", emptySummary());
            return out;
        }

        out.put("durationDeltaMillis", target.getDurationMillis() - base.getDurationMillis());
        out.put("commitChanged", !Objects.equals(norm(target.getGitCommitShort()), norm(base.getGitCommitShort())));
        out.put("branchChanged", !Objects.equals(norm(target.getGitBranch()), norm(base.getGitBranch())));

        Map<String, StageNodeDto> baseByName = indexStagesByName(base.getStages());
        Map<String, StageNodeDto> targetByName = indexStagesByName(target.getStages());

        int regressed = 0;
        int fixed = 0;
        int slower = 0;
        int faster = 0;
        int added = 0;
        int removed = 0;

        JSONArray stageDiffs = new JSONArray();
        for (Map.Entry<String, StageNodeDto> entry : targetByName.entrySet()) {
            String name = entry.getKey();
            StageNodeDto tStage = entry.getValue();
            StageNodeDto bStage = baseByName.get(name);
            JSONObject row = buildStageDiffRow(name, tStage, bStage);
            String changeType = row.getString("changeType");
            if ("REGRESSED".equals(changeType)) regressed++;
            else if ("FIXED".equals(changeType)) fixed++;
            else if ("SLOWER".equals(changeType)) slower++;
            else if ("FASTER".equals(changeType)) faster++;
            else if ("ADDED".equals(changeType)) added++;
            stageDiffs.add(row);
        }

        for (Map.Entry<String, StageNodeDto> entry : baseByName.entrySet()) {
            String name = entry.getKey();
            if (!targetByName.containsKey(name)) {
                stageDiffs.add(buildStageDiffRow(name, null, entry.getValue()));
                removed++;
            }
        }

        JSONObject summary = new JSONObject();
        summary.put("regressedCount", regressed);
        summary.put("fixedCount", fixed);
        summary.put("slowerCount", slower);
        summary.put("fasterCount", faster);
        summary.put("addedCount", added);
        summary.put("removedCount", removed);

        out.put("stages", stageDiffs);
        out.put("summary", summary);
        return out;
    }

    private static JSONObject buildStageDiffRow(String name, StageNodeDto tStage, StageNodeDto bStage) {
        JSONObject row = new JSONObject();
        row.put("name", name);
        String tStatus = tStage != null ? tStage.getStatus() : null;
        String bStatus = bStage != null ? bStage.getStatus() : null;
        long tDur = tStage != null ? tStage.getDurationMillis() : 0L;
        long bDur = bStage != null ? bStage.getDurationMillis() : 0L;
        long deltaMs = tDur - bDur;
        Integer deltaPct = (tStage != null && bStage != null && bDur > 0L)
                ? (int) Math.round(((double) deltaMs * 100.0) / (double) bDur)
                : null;

        String changeType = classifyChange(tStage, bStage, tStatus, bStatus, deltaMs, deltaPct);
        row.put("targetStatus", tStatus != null ? tStatus : JSONNull.getInstance());
        row.put("baseStatus", bStatus != null ? bStatus : JSONNull.getInstance());
        row.put("statusChanged", !Objects.equals(tStatus, bStatus));
        row.put("targetDurationMillis", tDur);
        row.put("baseDurationMillis", bDur);
        row.put("durationDeltaMillis", deltaMs);
        row.put("durationDeltaPct", deltaPct != null ? deltaPct : JSONNull.getInstance());
        row.put("changeType", changeType);
        row.put("targetErrorSummary",
                (tStage != null && tStage.getErrorSummary() != null)
                        ? tStage.getErrorSummary() : JSONNull.getInstance());
        return row;
    }

    private static String classifyChange(
            StageNodeDto tStage,
            StageNodeDto bStage,
            String tStatus,
            String bStatus,
            long deltaMs,
            Integer deltaPct) {
        if (bStage == null) return "ADDED";
        if (tStage == null) return "REMOVED";
        boolean tProblem = tStatus != null && PROBLEM_STATUSES.contains(tStatus);
        boolean bProblem = bStatus != null && PROBLEM_STATUSES.contains(bStatus);
        if (tProblem && !bProblem) return "REGRESSED";
        if (!tProblem && bProblem && "SUCCESS".equals(tStatus)) return "FIXED";
        if (deltaPct != null && deltaMs >= MIN_SIGNIFICANT_DELTA_MS && deltaPct >= MIN_SIGNIFICANT_DELTA_PCT) {
            return "SLOWER";
        }
        if (deltaPct != null && deltaMs <= -MIN_SIGNIFICANT_DELTA_MS && deltaPct <= -MIN_SIGNIFICANT_DELTA_PCT) {
            return "FASTER";
        }
        return "UNCHANGED";
    }

    private static Map<String, StageNodeDto> indexStagesByName(List<StageNodeDto> stages) {
        Map<String, StageNodeDto> map = new LinkedHashMap<>();
        if (stages == null) {
            return map;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (StageNodeDto st : stages) {
            if (st == null) continue;
            String baseName = (st.getName() != null && !st.getName().isBlank()) ? st.getName() : "Stage";
            int n = counts.merge(baseName, 1, Integer::sum);
            String key = n == 1 ? baseName : baseName + " (" + n + ")";
            map.put(key, st);
        }
        return map;
    }

    private static JSONObject runMetaJson(RunGraphDto run) {
        if (run == null) {
            return new JSONObject();
        }
        JSONObject m = new JSONObject();
        m.put("jobFullName", orNull(run.getJobFullName()));
        m.put("app", orNull(run.getApp()));
        m.put("buildNumber", run.getBuildNumber());
        m.put("buildUrl", orNull(run.getBuildUrl()));
        m.put("status", orNull(run.getStatus()));
        m.put("durationMillis", run.getDurationMillis());
        m.put("startTimeMillis", run.getStartTimeMillis());
        m.put("gitBranch", orNull(run.getGitBranch()));
        m.put("gitCommitShort", orNull(run.getGitCommitShort()));
        if (run.getTestTotal() > 0) {
            JSONObject t = new JSONObject();
            t.put("total", run.getTestTotal());
            t.put("failed", run.getTestFailed());
            t.put("skipped", run.getTestSkipped());
            t.put("passed", Math.max(0, run.getTestTotal() - run.getTestFailed() - run.getTestSkipped()));
            m.put("testSummary", t);
        } else {
            m.put("testSummary", JSONNull.getInstance());
        }
        return m;
    }

    private static JSONObject emptySummary() {
        JSONObject s = new JSONObject();
        s.put("regressedCount", 0);
        s.put("fixedCount", 0);
        s.put("slowerCount", 0);
        s.put("fasterCount", 0);
        s.put("addedCount", 0);
        s.put("removedCount", 0);
        return s;
    }

    private static String norm(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static Object orNull(String value) {
        return value != null ? value : JSONNull.getInstance();
    }
}
