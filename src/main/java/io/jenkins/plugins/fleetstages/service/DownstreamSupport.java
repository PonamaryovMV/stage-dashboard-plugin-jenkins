package io.jenkins.plugins.fleetstages.service;

import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Result;
import hudson.model.Run;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.model.DownstreamRunDto;
import io.jenkins.plugins.fleetstages.model.ParallelBranchDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jenkins.model.Jenkins;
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
            clonedStage.setNote(s.getNote());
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
}
