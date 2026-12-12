package io.jenkins.plugins.fleetstages.api;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.Item;
import hudson.model.ParametersAction;
import hudson.model.Queue;
import hudson.model.queue.QueueTaskFuture;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.RunRef;
import io.jenkins.plugins.fleetstages.model.FleetRunsResponse;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageLogDto;
import io.jenkins.plugins.fleetstages.service.DownstreamStageAssembler;
import io.jenkins.plugins.fleetstages.service.StageLogService;
import io.jenkins.plugins.fleetstages.service.StageTreeExtractor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.servlet.http.HttpServletResponse;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest;
import org.kohsuke.stapler.WebMethod;
import org.kohsuke.stapler.verb.GET;
import org.kohsuke.stapler.verb.POST;

/**
 * Stapler REST endpoints for Fleet Stages ({@code runs}, {@code stage-log}, {@code abort}, {@code rebuild}).
 */
public class FleetStagesRestApi {

    private static final Logger LOGGER = Logger.getLogger(FleetStagesRestApi.class.getName());
    private static final int MAX_STAGE_LOG_BYTES = StageLogService.FULL_MAX_BYTES;
    private final AbstractFolder<?> folder;
    private final WorkflowJob jobScope;

    public FleetStagesRestApi() {
        this.folder = null;
        this.jobScope = null;
    }

    public FleetStagesRestApi(AbstractFolder<?> folder) {
        this.folder = folder;
        this.jobScope = null;
    }

    public FleetStagesRestApi(WorkflowJob jobScope) {
        this.folder = null;
        this.jobScope = jobScope;
    }

    @GET
    @WebMethod(name = "runs")
    public HttpResponse doRuns(
            @QueryParameter String fp,
            @QueryParameter String status,
            @QueryParameter String q,
            @QueryParameter(fixEmpty = true) Integer limit,
            @QueryParameter(fixEmpty = true) Integer maxDepth) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);

        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        int defaultLimit = cfg != null ? cfg.getDefaultRunLimit() : 25;
        int defaultDepth = cfg != null ? cfg.getMaxDownstreamDepth() : DownstreamStageAssembler.DEFAULT_MAX_DEPTH;
        int effectiveLimit = clamp((limit != null && limit > 0) ? limit : defaultLimit, 1, 100);
        int effectiveMaxDepth = clamp(maxDepth != null ? maxDepth : defaultDepth, 0, 3);

        FleetRunIndex index = FleetRunIndex.get();
        String rootFolderFullName = folder != null ? folder.getFullName() : "";
        List<RunRef> refs = jobScope != null
                ? index.getRecentRunsForJob(jobScope, status, q, effectiveLimit)
                : index.getRecentRuns(folder, fp, status, q, effectiveLimit);
        List<String> folders = jobScope != null ? Collections.emptyList() : index.getChildFolderNames(folder);

        List<RunGraphDto> runs = new ArrayList<>(
                index.getQueuedRuns(folder, jobScope, fp, status, q, resolveContextPrefix()));

        for (RunRef ref : refs) {
            WorkflowJob job = jenkins.getItemByFullName(ref.getJobFullName(), WorkflowJob.class);
            WorkflowRun run = (job != null && job.hasPermission(Item.READ))
                    ? job.getBuildByNumber(ref.getBuildNumber()) : null;
            if (run == null) continue;
            RunGraphDto graph = DownstreamStageAssembler.assembleRunGraph(run, rootFolderFullName, effectiveMaxDepth);
            if (graph == null) continue;

            String expectedFp = FleetRunIndex.extractFp(rootFolderFullName, ref.getJobFullName());
            String expectedUid = StageTreeExtractor.computeUid(
                    rootFolderFullName, ref.getJobFullName(), ref.getAppName(), ref.getBuildNumber());
            boolean canAbort = run.isBuilding() && job.hasPermission(Item.CANCEL);
            boolean canRebuild = !run.isBuilding() && job.hasPermission(Item.BUILD) && job.isBuildable();
            runs.add(graph.withScopeAndPermissions(expectedUid, expectedFp, canAbort, canRebuild));
        }

        runs.sort(Comparator
                .comparing((RunGraphDto r) -> !(r.isQueued() || r.isBuilding()))
                .thenComparing(RunGraphDto::isQueued, Comparator.reverseOrder())
                .thenComparing(Comparator.comparingLong(RunGraphDto::getStartTimeMillis).reversed())
                .thenComparing(Comparator.comparingInt(RunGraphDto::getBuildNumber).reversed()));
        if (runs.size() > effectiveLimit) {
            runs = new ArrayList<>(runs.subList(0, effectiveLimit));
        }

        boolean hasRunning = runs.stream().anyMatch(r -> r.isBuilding() || r.isQueued());
        FleetRunsResponse response = new FleetRunsResponse(System.currentTimeMillis(), hasRunning, folders, runs);
        return jsonResponse(HttpServletResponse.SC_OK, response.toJson().toString());
    }

    @GET
    @WebMethod(name = "stage-log")
    public HttpResponse doStageLog(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter String nodeId,
            @QueryParameter(fixEmpty = true) Integer maxBytes,
            @QueryParameter(fixEmpty = true) Boolean full) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || nodeId == null || nodeId.isBlank() || build <= 0) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing or invalid job, build, or nodeId");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) {
            return jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        }
        wfJob.checkPermission(Item.READ);
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) {
            return jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");
        }
        int defaultBudget = Boolean.TRUE.equals(full)
                ? StageLogService.FULL_MAX_BYTES
                : StageLogService.DEFAULT_MAX_BYTES;
        int effectiveMaxBytes = clamp(
                (maxBytes != null && maxBytes > 0) ? maxBytes : defaultBudget,
                1, MAX_STAGE_LOG_BYTES);
        StageLogDto dto = StageLogService.getStageLog(run, nodeId, effectiveMaxBytes);
        return jsonResponse(HttpServletResponse.SC_OK, dto.toJson().toString());
    }

    @POST
    @WebMethod(name = "abort")
    public HttpResponse doAbort(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter(fixEmpty = true) Long queueId) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank()) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing job");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) {
            return jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        }
        wfJob.checkPermission(Item.CANCEL);

        if (queueId != null && queueId > 0L) {
            Queue.Item item = jenkins.getQueue().getItem(queueId);
            if (item != null && wfJob.equals(item.task)) {
                jenkins.getQueue().cancel(item);
            }
            return okJson(false);
        }
        if (build <= 0) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing build or queueId");
        }
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) {
            return jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");
        }
        if (run.isBuilding()) {
            try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
                run.doTerm();
                if (run.isBuilding()) {
                    Thread.sleep(250);
                }
                if (run.isBuilding()) {
                    run.doKill();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return jsonError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Interrupted while aborting build");
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "doAbort failed", ex);
                return jsonError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Failed to abort build");
            }
        }
        return okJson(false);
    }

    @POST
    @WebMethod(name = "rebuild")
    public HttpResponse doRebuild(@QueryParameter String job, @QueryParameter int build) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || build <= 0) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing job or build");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) {
            return jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        }
        wfJob.checkPermission(Item.BUILD);
        if (!wfJob.isBuildable()) {
            return jsonError(HttpServletResponse.SC_BAD_REQUEST, "Job is disabled");
        }
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) {
            return jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");
        }
        List<Action> actions = new ArrayList<>();
        ParametersAction params = run.getAction(ParametersAction.class);
        if (params != null) {
            actions.add(params);
        }
        actions.add(new CauseAction(new Cause.UserIdCause()));
        QueueTaskFuture<WorkflowRun> future = wfJob.scheduleBuild2(0, actions.toArray(new Action[0]));
        return okJson(future != null);
    }

    private void checkRootPermission(Jenkins jenkins) {
        if (jobScope != null) {
            jobScope.checkPermission(Item.READ);
        } else if (folder != null) {
            folder.checkPermission(Item.READ);
        } else {
            jenkins.checkPermission(Jenkins.READ);
        }
    }

    private static HttpResponse okJson(boolean includeQueued) {
        JSONObject obj = new JSONObject();
        obj.put("ok", true);
        if (includeQueued) {
            obj.put("queued", true);
        }
        return jsonResponse(HttpServletResponse.SC_OK, obj.toString());
    }

    private static HttpResponse jsonError(int status, String message) {
        JSONObject err = new JSONObject();
        err.put("error", message);
        return jsonResponse(status, err.toString());
    }

    private static HttpResponse jsonResponse(int status, String jsonBody) {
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

    private static String resolveContextPrefix() {
        StaplerRequest req = Stapler.getCurrentRequest();
        if (req == null) return "";
        String ctx = req.getContextPath();
        return (ctx == null || "/".equals(ctx)) ? "" : ctx;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
