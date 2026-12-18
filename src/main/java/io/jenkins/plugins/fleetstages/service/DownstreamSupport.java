package io.jenkins.plugins.fleetstages.service;

import hudson.model.Cause;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Result;
import hudson.model.Run;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.model.DownstreamRunDto;
import io.jenkins.plugins.fleetstages.model.ParallelBranchDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import io.jenkins.plugins.fleetstages.model.UpstreamRunDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest;

/**
 * Package-private helper methods for {@link DownstreamStageAssembler}.
 */
final class DownstreamSupport {

    private DownstreamSupport() {
    }

    static boolean existsUnderSystem(Jenkins jenkins, String fullName) {
        try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
            return jenkins.getItemByFullName(fullName, Job.class) != null;
        }
    }

    static DownstreamRunDto restrictedDto() {
        return new DownstreamRunDto(
                null, "Restricted", 0, null, "UNKNOWN", 0L, true, Collections.emptyList());
    }

    static void stripConsumedWrapperBranches(StageNodeDto stage, Set<String> wrapperBranchIds) {
        if (wrapperBranchIds.isEmpty() || stage.getParallelBranches().isEmpty()) {
            return;
        }
        List<ParallelBranchDto> kept = new ArrayList<>();
        for (ParallelBranchDto branch : stage.getParallelBranches()) {
            boolean isConsumedWrapper = branch.getStages().size() == 1
                    && wrapperBranchIds.contains(branch.getStages().get(0).getNodeId());
            if (!isConsumedWrapper) {
                kept.add(branch);
            }
        }
        stage.setParallelBranches(kept);
    }

    static List<StageNodeDto> cloneStages(List<StageNodeDto> stages) {
        if (stages == null || stages.isEmpty()) {
            return new ArrayList<>();
        }
        List<StageNodeDto> copy = new ArrayList<>(stages.size());
        for (StageNodeDto s : stages) {
            List<ParallelBranchDto> branchesCopy = new ArrayList<>(s.getParallelBranches().size());
            for (ParallelBranchDto b : s.getParallelBranches()) {
                branchesCopy.add(new ParallelBranchDto(b.getName(), cloneStages(b.getStages())));
            }
            StageNodeDto clonedStage = new StageNodeDto(
                    s.getNodeId(), s.getName(), s.getStatus(), s.getDurationMillis(),
                    s.getIconHint(), s.getErrorSummary(), s.getDownstream(), branchesCopy,
                    s.getOverflowCount(), s.getNodeName());
            clonedStage.setStartTimeMillis(s.getStartTimeMillis());
            clonedStage.setNote(s.getNote());
            clonedStage.setDescription(s.getDescription());
            copy.add(clonedStage);
        }
        return copy;
    }

    static void indexStages(List<StageNodeDto> stages, Map<String, StageNodeDto> byNodeId) {
        for (StageNodeDto stage : stages) {
            byNodeId.put(stage.getNodeId(), stage);
            for (ParallelBranchDto branch : stage.getParallelBranches()) {
                indexStages(branch.getStages(), byNodeId);
            }
        }
    }

    static String resolveGenericStatus(Run<?, ?> run) {
        if (run.isBuilding()) return "RUNNING";
        Result r = run.getResult();
        if (r == null || Result.SUCCESS.equals(r)) return "SUCCESS";
        if (Result.UNSTABLE.equals(r)) return "UNSTABLE";
        return (Result.ABORTED.equals(r) || Result.NOT_BUILT.equals(r)) ? "ABORTED" : "FAILED";
    }

    static String resolveContextPrefix() {
        StaplerRequest req = Stapler.getCurrentRequest();
        if (req == null) return "";
        String ctx = req.getContextPath();
        return (ctx == null || "/".equals(ctx)) ? "" : ctx;
    }

    static UpstreamChain resolveUpstreamChain(WorkflowRun run, int maxDepth) {
        int clamped = Math.max(0, Math.min(DownstreamStageAssembler.HARD_MAX_UPSTREAM_DEPTH, maxDepth));
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (run == null || clamped == 0 || jenkins == null) {
            return UpstreamChain.EMPTY;
        }
        Set<String> visited = new HashSet<>();
        visited.add(FleetRunIndex.runKey(run));
        List<UpstreamRunDto> chain = new ArrayList<>();
        int overflow = 0;

        Cause.UpstreamCause cause = firstUpstreamCause(run.getCauses());
        while (cause != null) {
            String key = cause.getUpstreamProject() + "#" + cause.getUpstreamBuild();
            if (!visited.add(key)) {
                break;
            }
            if (chain.size() >= clamped) {
                overflow++;
                Cause.UpstreamCause extra = firstUpstreamCause(cause.getUpstreamCauses());
                while (extra != null && overflow < 20) {
                    String extraKey = extra.getUpstreamProject() + "#" + extra.getUpstreamBuild();
                    if (!visited.add(extraKey)) break;
                    overflow++;
                    extra = firstUpstreamCause(extra.getUpstreamCauses());
                }
                break;
            }

            Job<?, ?> upJob = jenkins.getItemByFullName(cause.getUpstreamProject(), Job.class);
            Cause.UpstreamCause nextCause = firstUpstreamCause(cause.getUpstreamCauses());
            if (upJob == null) {
                if (existsUnderSystem(jenkins, cause.getUpstreamProject())) {
                    chain.add(UpstreamRunDto.restrictedDto());
                } else {
                    break;
                }
            } else if (!upJob.hasPermission(Item.READ)) {
                chain.add(UpstreamRunDto.restrictedDto());
            } else {
                Run<?, ?> upRun = upJob.getBuildByNumber(cause.getUpstreamBuild());
                if (upRun != null) {
                    Cause.UpstreamCause fromRun = firstUpstreamCause(upRun.getCauses());
                    if (fromRun != null) {
                        nextCause = fromRun;
                    }
                    boolean building = upRun.isBuilding();
                    long dur = building
                            ? Math.max(0L, System.currentTimeMillis() - upRun.getStartTimeInMillis())
                            : upRun.getDuration();
                    String status = (upRun instanceof WorkflowRun)
                            ? FleetRunIndex.resolveRunStatus((WorkflowRun) upRun)
                            : resolveGenericStatus(upRun);
                    String url = resolveContextPrefix() + "/" + upRun.getUrl();
                    chain.add(new UpstreamRunDto(
                            upJob.getFullName(), upJob.getDisplayName(), upRun.getNumber(),
                            upRun.getDisplayName(), url, status, dur, false));
                } else {
                    chain.add(new UpstreamRunDto(
                            upJob.getFullName(), upJob.getDisplayName(), cause.getUpstreamBuild(),
                            null, null, "UNKNOWN", 0L, false));
                }
            }
            cause = nextCause;
        }
        Collections.reverse(chain);
        return new UpstreamChain(chain, overflow);
    }

    private static Cause.UpstreamCause firstUpstreamCause(List<? extends Cause> causes) {
        if (causes == null) return null;
        for (Cause c : causes) {
            if (c instanceof Cause.UpstreamCause) {
                Cause.UpstreamCause uc = (Cause.UpstreamCause) c;
                if (uc.getUpstreamProject() != null && !uc.getUpstreamProject().isBlank()) {
                    return uc;
                }
            }
        }
        return null;
    }

    static final class UpstreamChain {
        static final UpstreamChain EMPTY = new UpstreamChain(Collections.emptyList(), 0);
        final List<UpstreamRunDto> items;
        final int overflowCount;

        private UpstreamChain(List<UpstreamRunDto> items, int overflowCount) {
            this.items = items;
            this.overflowCount = overflowCount;
        }
    }
}
