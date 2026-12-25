package io.jenkins.plugins.fleetstages.api;

import hudson.model.Cause;
import hudson.model.Executor;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Queue;
import hudson.model.Result;
import hudson.model.Run;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.RunRef;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.support.steps.build.DownstreamBuildAction;
import org.jenkinsci.plugins.workflow.support.steps.build.DownstreamBuildAction.DownstreamBuild;

/**
 * Graceful cascading build abort helper.
 * Resolves downstream builds and queued child items under the caller's ACL,
 * enforces {@link Item#CANCEL} per target job, calls {@link WorkflowRun#doStop()}
 * (instead of immediate {@code doTerm}/{@code doKill}), and schedules a delayed
 * {@code doTerm()} escalation only if a pipeline stays stuck.
 */
final class FleetAbortSupport {

    static final int MAX_CASCADE_DEPTH = 5;
    static final long TERM_ESCALATION_MS = 5_000L;

    private static final Logger LOGGER = Logger.getLogger(FleetAbortSupport.class.getName());
    private static final ScheduledExecutorService ABORT_ESCALATOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "fleet-abort-escalator");
        t.setDaemon(true);
        return t;
    });

    private FleetAbortSupport() {
    }

    static AbortResult abortCascade(Jenkins jenkins, WorkflowRun rootRun) {
        String rootKey = FleetRunIndex.runKey(rootRun);
        Set<String> visitedKeys = new HashSet<>();
        Set<String> knownRunKeys = new HashSet<>();
        if (!rootKey.isEmpty()) {
            visitedKeys.add(rootKey);
            knownRunKeys.add(rootKey);
        }

        List<Run<?, ?>> authorizedDownstream = new ArrayList<>();
        int skippedCount = collectAuthorizedDownstream(jenkins, rootRun, visitedKeys, knownRunKeys, authorizedDownstream);

        List<Queue.Item> authorizedQueue = new ArrayList<>();
        skippedCount += collectAuthorizedQueueItems(jenkins, knownRunKeys, authorizedQueue);

        int cancelledQueueCount = 0;
        for (Queue.Item item : authorizedQueue) {
            try {
                if (jenkins.getQueue().cancel(item)) {
                    cancelledQueueCount++;
                }
            } catch (Exception ex) {
                LOGGER.log(Level.FINE, "Failed to cancel queued downstream item", ex);
            }
        }

        int stoppedCount = 0;
        try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
            if (rootRun.isBuilding()) {
                stopSingleRun(rootRun);
                stoppedCount++;
            }
            for (Run<?, ?> childRun : authorizedDownstream) {
                if (childRun.isBuilding()) {
                    stopSingleRun(childRun);
                    stoppedCount++;
                }
            }
        }
        return new AbortResult(stoppedCount, cancelledQueueCount, skippedCount);
    }

    private static int collectAuthorizedDownstream(
            Jenkins jenkins,
            WorkflowRun rootRun,
            Set<String> visitedKeys,
            Set<String> knownRunKeys,
            List<Run<?, ?>> outRuns) {
        int skipped = 0;
        Deque<DepthEntry> queue = new ArrayDeque<>();
        queue.add(new DepthEntry(rootRun, 0));

        while (!queue.isEmpty()) {
            DepthEntry entry = queue.poll();
            if (entry.depth >= MAX_CASCADE_DEPTH) {
                continue;
            }
            for (TargetRef target : findDirectDownstreamTargets(entry.run)) {
                String key = target.jobFullName + "#" + target.buildNumber;
                if (!visitedKeys.add(key)) {
                    continue;
                }
                Job<?, ?> childJob = jenkins.getItemByFullName(target.jobFullName, Job.class);
                if (childJob == null) {
                    // Do not leak existence of unauthorized/missing jobs.
                    continue;
                }
                if (!childJob.hasPermission(Item.CANCEL)) {
                    skipped++;
                    continue;
                }
                Run<?, ?> childRun = childJob.getBuildByNumber(target.buildNumber);
                if (childRun == null) {
                    continue;
                }
                knownRunKeys.add(key);
                if (childRun.isBuilding()) {
                    outRuns.add(childRun);
                }
                queue.add(new DepthEntry(childRun, entry.depth + 1));
            }
        }
        return skipped;
    }

    private static List<TargetRef> findDirectDownstreamTargets(Run<?, ?> parentRun) {
        List<TargetRef> targets = new ArrayList<>();
        DownstreamBuildAction action = parentRun.getAction(DownstreamBuildAction.class);
        if (action != null) {
            for (DownstreamBuild db : action.getDownstreamBuilds()) {
                String jobName = db.getJobFullName();
                Integer buildNum = db.getBuildNumber();
                if (jobName != null && !jobName.isBlank() && buildNum != null && buildNum > 0) {
                    targets.add(new TargetRef(jobName, buildNum));
                }
            }
        }
        if (parentRun instanceof WorkflowRun) {
            String parentKey = FleetRunIndex.runKey((WorkflowRun) parentRun);
            if (!parentKey.isEmpty()) {
                for (RunRef ref : FleetRunIndex.get().getDownstreamRefs(parentKey)) {
                    targets.add(new TargetRef(ref.getJobFullName(), ref.getBuildNumber()));
                }
            }
        }
        return targets;
    }

    private static int collectAuthorizedQueueItems(
            Jenkins jenkins, Set<String> knownRunKeys, List<Queue.Item> outItems) {
        if (knownRunKeys.isEmpty()) {
            return 0;
        }
        int skipped = 0;
        for (Queue.Item item : jenkins.getQueue().getItems()) {
            if (!isTriggeredByAny(item, knownRunKeys)) {
                continue;
            }
            if (item.task instanceof Item && !((Item) item.task).hasPermission(Item.CANCEL)) {
                skipped++;
                continue;
            }
            outItems.add(item);
        }
        return skipped;
    }

    private static boolean isTriggeredByAny(Queue.Item item, Set<String> knownRunKeys) {
        for (Cause cause : item.getCauses()) {
            if (cause instanceof Cause.UpstreamCause) {
                Cause.UpstreamCause up = (Cause.UpstreamCause) cause;
                String project = up.getUpstreamProject();
                int build = up.getUpstreamBuild();
                if (project != null && build > 0 && knownRunKeys.contains(project + "#" + build)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void stopSingleRun(Run<?, ?> run) {
        try {
            if (run instanceof WorkflowRun) {
                WorkflowRun wfRun = (WorkflowRun) run;
                wfRun.doStop();
                if (wfRun.isBuilding()) {
                    ABORT_ESCALATOR.schedule(() -> {
                        if (wfRun.isBuilding()) {
                            try (ACLContext ignoredBg = ACL.as2(ACL.SYSTEM2)) {
                                if (wfRun.isBuilding()) {
                                    wfRun.doTerm();
                                }
                            } catch (Exception ex) {
                                LOGGER.log(Level.FINE, "Background doTerm failed", ex);
                            }
                        }
                    }, TERM_ESCALATION_MS, TimeUnit.MILLISECONDS);
                }
            } else {
                Executor exec = run.getExecutor();
                if (exec != null) {
                    exec.interrupt(Result.ABORTED);
                }
            }
        } catch (Exception ex) {
            LOGGER.log(Level.WARNING, "Failed to stop build " + run.getExternalizableId(), ex);
        }
    }

    static JSONObject toJson(AbortResult result) {
        JSONObject obj = new JSONObject();
        obj.put("ok", true);
        obj.put("stoppedCount", result.stoppedCount);
        obj.put("cancelledQueueCount", result.cancelledQueueCount);
        obj.put("skippedCount", result.skippedCount);
        return obj;
    }

    private static final class DepthEntry {
        private final Run<?, ?> run;
        private final int depth;

        private DepthEntry(Run<?, ?> run, int depth) {
            this.run = run;
            this.depth = depth;
        }
    }

    private static final class TargetRef {
        private final String jobFullName;
        private final int buildNumber;

        private TargetRef(String jobFullName, int buildNumber) {
            this.jobFullName = jobFullName;
            this.buildNumber = buildNumber;
        }
    }

    static final class AbortResult {
        final int stoppedCount;
        final int cancelledQueueCount;
        final int skippedCount;

        AbortResult(int stoppedCount, int cancelledQueueCount, int skippedCount) {
            this.stoppedCount = stoppedCount;
            this.cancelledQueueCount = cancelledQueueCount;
            this.skippedCount = skippedCount;
        }
    }
}
