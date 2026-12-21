package io.jenkins.plugins.fleetstages.api;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.Item;
import hudson.model.ParametersAction;
import hudson.model.Queue;
import hudson.model.User;
import hudson.model.queue.QueueTaskFuture;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.FleetEventBus;
import io.jenkins.plugins.fleetstages.index.FleetRunIndex;
import io.jenkins.plugins.fleetstages.index.GraphCache;
import io.jenkins.plugins.fleetstages.index.RunRef;
import io.jenkins.plugins.fleetstages.model.FailureClusterDto;
import io.jenkins.plugins.fleetstages.model.FleetRunsResponse;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageLogDto;
import io.jenkins.plugins.fleetstages.service.ArgoCdService;
import io.jenkins.plugins.fleetstages.service.DownstreamStageAssembler;
import io.jenkins.plugins.fleetstages.service.FailureClusterDetector;
import io.jenkins.plugins.fleetstages.service.FleetI18nService;
import io.jenkins.plugins.fleetstages.service.RunCompareService;
import io.jenkins.plugins.fleetstages.service.StageLogService;
import io.jenkins.plugins.fleetstages.service.StageTreeExtractor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.servlet.http.HttpServletResponse;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.cps.replay.ReplayAction;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.HttpResponses;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest;
import org.kohsuke.stapler.WebMethod;
import org.kohsuke.stapler.verb.GET;
import org.kohsuke.stapler.verb.POST;

/**
 * Stapler REST endpoints for Fleet Stages ({@code runs}, {@code stage-log}, {@code abort}, {@code rebuild}, {@code presets}).
 */
public class FleetStagesRestApi {

    private static final Logger LOGGER = Logger.getLogger(FleetStagesRestApi.class.getName());
    private static final ScheduledExecutorService ABORT_ESCALATOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "fleet-abort-escalator");
        t.setDaemon(true);
        return t;
    });
    private static final int MAX_STAGE_LOG_BYTES = StageLogService.FULL_MAX_BYTES;
    private final AbstractFolder<?> folder;
    private final WorkflowJob jobScope;
    private final WorkflowRun runScope;

    public FleetStagesRestApi() {
        this.folder = null;
        this.jobScope = null;
        this.runScope = null;
    }

    public FleetStagesRestApi(AbstractFolder<?> folder) {
        this.folder = folder;
        this.jobScope = null;
        this.runScope = null;
    }

    public FleetStagesRestApi(WorkflowJob jobScope) {
        this.folder = null;
        this.jobScope = jobScope;
        this.runScope = null;
    }

    public FleetStagesRestApi(WorkflowRun runScope) {
        this.folder = null;
        this.jobScope = null;
        this.runScope = runScope;
    }

    @GET
    @WebMethod(name = "runs")
    public HttpResponse doRuns(
            @QueryParameter String fp,
            @QueryParameter String status,
            @QueryParameter String q,
            @QueryParameter String tag,
            @QueryParameter String tagMode,
            @QueryParameter boolean mine,
            @QueryParameter boolean latestPerJob,
            @QueryParameter boolean hideQueued,
            @QueryParameter(fixEmpty = true) Long sinceRev,
            @QueryParameter String includeI18n,
            @QueryParameter(fixEmpty = true) Integer limit,
            @QueryParameter(fixEmpty = true) Long beforeStartTime,
            @QueryParameter(fixEmpty = true) Integer offset,
            @QueryParameter(fixEmpty = true) Integer maxDepth,
            @QueryParameter(fixEmpty = true) Integer maxUpstreamDepth) {
        long startNanos = System.nanoTime();
        boolean notModified = false;
        try {
            Jenkins jenkins = Jenkins.get();
            checkRootPermission(jenkins);

            int effectiveOffset = (offset != null && offset > 0) ? Math.min(offset, 10_000) : 0;
            boolean isPaginated = (beforeStartTime != null && beforeStartTime > 0L) || effectiveOffset > 0;
            long currentRev = FleetEventBus.get().currentRevision();
            if (!isPaginated && sinceRev != null && sinceRev.longValue() == currentRev) {
                notModified = true;
                return FleetPresetSupport.notModifiedResponse();
            }

        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        int defaultLimit = cfg != null ? cfg.getDefaultRunLimit() : 5;
        int defaultDepth = cfg != null ? cfg.getMaxDownstreamDepth() : DownstreamStageAssembler.DEFAULT_MAX_DEPTH;
        int effectiveLimit = clamp((limit != null && limit > 0) ? limit : defaultLimit, 1, 100);
        int effectiveMaxDepth = clamp(maxDepth != null ? maxDepth : defaultDepth, 0, 3);
        int effectiveMaxUpstreamDepth = clamp(
                maxUpstreamDepth != null ? maxUpstreamDepth : DownstreamStageAssembler.DEFAULT_MAX_UPSTREAM_DEPTH,
                0, DownstreamStageAssembler.HARD_MAX_UPSTREAM_DEPTH);
        StaplerRequest req = Stapler.getCurrentRequest();
        List<String> tagTokens = FleetPresetSupport.parseTagTokens(tag, req != null ? req.getParameterValues("tag") : null);
        List<String> queryExcludedTags = FleetPresetSupport.extractExcludedTagTokensFromQuery(q);
        boolean hasTagFilter = !tagTokens.isEmpty();
        boolean hasQueryTagExclusions = !queryExcludedTags.isEmpty();
        String mineUserId = null;
        if (mine) {
            User currentUser = User.current();
            mineUserId = currentUser != null ? currentUser.getId() : "";
        }
        boolean needsPostFilter = hasTagFilter || hasQueryTagExclusions || mine;
        int fetchLimit = needsPostFilter
                ? Math.max(effectiveLimit + effectiveOffset + 1, cfg != null ? cfg.getMaxRunsPerFolder() : 300)
                : effectiveLimit + 1;

        FleetRunIndex index = FleetRunIndex.get();
        String rootFolderFullName = folder != null ? folder.getFullName() : "";
        List<String> folders = (jobScope != null || runScope != null)
                ? Collections.emptyList()
                : index.getChildFolderNames(folder);

        Set<String> availableTags = new TreeSet<>();
        List<RunGraphDto> runs = new ArrayList<>();
        if (runScope != null) {
            WorkflowJob job = runScope.getParent();
            if (job != null && job.hasPermission(Item.READ)) {
                String expectedUid = StageTreeExtractor.computeUid(
                        "", job.getFullName(), job.getName(), runScope.getNumber());
                RunGraphDto scoped = assembleScopedRun(
                        runScope, job, "", effectiveMaxDepth, effectiveMaxUpstreamDepth, "", expectedUid);
                if (scoped != null) {
                    FleetPresetSupport.collectAvailableTags(scoped, availableTags);
                    runs.add(scoped);
                }
            }
        } else {
            availableTags.addAll(jobScope != null
                    ? index.getAvailableTagsForJob(jobScope)
                    : index.getAvailableTags(folder));
            int indexOffset = needsPostFilter ? 0 : effectiveOffset;
            List<RunRef> refs = jobScope != null
                    ? index.getRecentRunsForJob(jobScope, status, q, fetchLimit, beforeStartTime, indexOffset)
                    : index.getRecentRuns(folder, fp, status, q, fetchLimit, latestPerJob, beforeStartTime, indexOffset);
            if (!hideQueued && !isPaginated) {
                for (RunGraphDto qRun : index.getQueuedRuns(folder, jobScope, fp, status, q, resolveContextPrefix(), mineUserId)) {
                    FleetPresetSupport.collectAvailableTags(qRun, availableTags);
                    if (hasTagFilter && !FleetPresetSupport.matchesTagFilter(qRun, tagTokens, tagMode)) {
                        continue;
                    }
                    if (hasQueryTagExclusions && !FleetPresetSupport.matchesTagFilter(qRun, queryExcludedTags, "or")) {
                        continue;
                    }
                    runs.add(qRun);
                }
            }

            Map<String, WorkflowJob> readableJobs = new HashMap<>();
            int skippedPostFilter = 0;
            for (RunRef ref : refs) {
                WorkflowJob job = resolveReadableJob(jenkins, readableJobs, ref.getJobFullName());
                WorkflowRun run = job != null ? job.getBuildByNumber(ref.getBuildNumber()) : null;
                if (run == null) continue;
                if (mine && !FleetPresetSupport.isStartedByUser(run.getCauses(), mineUserId)) continue;

                String expectedFp = FleetRunIndex.extractFp(rootFolderFullName, ref.getJobFullName());
                String expectedUid = StageTreeExtractor.computeUid(
                        rootFolderFullName, ref.getJobFullName(), ref.getAppName(), ref.getBuildNumber());
                if (hasTagFilter || hasQueryTagExclusions) {
                    RunGraphDto base = GraphCache.get().getOrCompute(
                            ref.getKey(), run.isBuilding(),
                            () -> StageTreeExtractor.extractRunGraph(run, rootFolderFullName, ""));
                    if (base == null) continue;
                    FleetPresetSupport.collectAvailableTags(base, availableTags);
                    if (hasTagFilter && !FleetPresetSupport.matchesTagFilter(base, tagTokens, tagMode)) continue;
                    if (hasQueryTagExclusions && !FleetPresetSupport.matchesTagFilter(base, queryExcludedTags, "or")) continue;
                }
                if (needsPostFilter && skippedPostFilter < effectiveOffset) {
                    skippedPostFilter++;
                    continue;
                }

                RunGraphDto scoped = assembleScopedRun(
                        run, job, rootFolderFullName, effectiveMaxDepth, effectiveMaxUpstreamDepth, expectedFp, expectedUid);
                if (scoped == null) continue;
                if (!hasTagFilter && !hasQueryTagExclusions) {
                    FleetPresetSupport.collectAvailableTags(scoped, availableTags);
                }
                runs.add(scoped);
                if (runs.size() > effectiveLimit) {
                    break;
                }
            }
        }

        runs.sort(Comparator
                .comparing((RunGraphDto r) -> !(r.isQueued() || r.isBuilding()))
                .thenComparing(RunGraphDto::isQueued, Comparator.reverseOrder())
                .thenComparing(Comparator.comparingLong(RunGraphDto::getStartTimeMillis).reversed())
                .thenComparing(Comparator.comparingInt(RunGraphDto::getBuildNumber).reversed()));
        boolean hasMore = runs.size() > effectiveLimit;
        if (hasMore) {
            runs = new ArrayList<>(runs.subList(0, effectiveLimit));
        }
        Long nextBeforeStartTime = null;
        if (hasMore) {
            for (int i = runs.size() - 1; i >= 0; i--) {
                RunGraphDto tail = runs.get(i);
                if (!tail.isQueued() && tail.getStartTimeMillis() > 0L) {
                    nextBeforeStartTime = tail.getStartTimeMillis();
                    break;
                }
            }
        }

        boolean hasRunning = runs.stream().anyMatch(r -> r.isBuilding() || r.isQueued());
        boolean clusteringEnabled = cfg == null || cfg.isEnableFailureClustering();
        List<FailureClusterDto> clusters = clusteringEnabled
                ? FailureClusterDetector.detect(runs)
                : Collections.emptyList();
        FleetRunsResponse response = new FleetRunsResponse(
                System.currentTimeMillis(), hasRunning, folders,
                new ArrayList<>(availableTags), clusters, runs);
        response.setRev(currentRev);
        response.setHasMore(hasMore);
        response.setNextBeforeStartTime(nextBeforeStartTime);
            if (!"false".equalsIgnoreCase(includeI18n) && !"0".equals(includeI18n)) {
                Locale locale = req != null ? req.getLocale() : Locale.ENGLISH;
                response.setI18n(FleetI18nService.messagesFor(locale));
            }
            return FleetPresetSupport.jsonResponse(HttpServletResponse.SC_OK, response.toJson().toString());
        } finally {
            FleetDiagnosticsSupport.recordRunsRequest(System.nanoTime() - startNanos, notModified);
        }
    }

    @GET
    @WebMethod(name = "stage-log")
    public HttpResponse doStageLog(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter String nodeId,
            @QueryParameter(fixEmpty = true) Integer maxBytes,
            @QueryParameter(fixEmpty = true) Boolean full,
            @QueryParameter(fixEmpty = true) Long startByte,
            @QueryParameter(fixEmpty = true) String cursors) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || nodeId == null || nodeId.isBlank() || build <= 0) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing or invalid job, build, or nodeId");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        wfJob.checkPermission(Item.READ);
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");

        int defaultBudget = Boolean.TRUE.equals(full)
                ? StageLogService.FULL_MAX_BYTES : StageLogService.DEFAULT_MAX_BYTES;
        int effectiveMaxBytes = clamp(
                (maxBytes != null && maxBytes > 0) ? maxBytes : defaultBudget, 1, MAX_STAGE_LOG_BYTES);
        StageLogDto dto = StageLogService.getStageLog(run, nodeId, effectiveMaxBytes, startByte, cursors);
        return FleetPresetSupport.jsonResponse(HttpServletResponse.SC_OK, dto.toJson().toString());
    }

    @GET
    @WebMethod(name = "stage-log-raw")
    public HttpResponse doStageLogRaw(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter String nodeId) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || nodeId == null || nodeId.isBlank() || build <= 0) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing or invalid job, build, or nodeId");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        wfJob.checkPermission(Item.READ);
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");

        String stageName = StageLogService.getStageName(run, nodeId);
        String safeJob = job.replaceAll("[^A-Za-z0-9._-]+", "_");
        String safeStage = (stageName != null && !stageName.isBlank() ? stageName : "stage")
                .replaceAll("[^A-Za-z0-9._-]+", "_");
        String filename = safeJob + "-" + build + "-" + safeStage + ".log";
        return (req, rsp, node) -> {
            rsp.setStatus(HttpServletResponse.SC_OK);
            rsp.setContentType("text/plain; charset=utf-8");
            rsp.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            StageLogService.writeStageLogRaw(run, nodeId, rsp.getWriter());
        };
    }

    @POST
    @WebMethod(name = "abort")
    public HttpResponse doAbort(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter(fixEmpty = true) Long queueId) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank()) return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing job");
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        wfJob.checkPermission(Item.CANCEL);

        if (queueId != null && queueId > 0L) {
            Queue.Item item = jenkins.getQueue().getItem(queueId);
            if (item != null && wfJob.equals(item.task)) jenkins.getQueue().cancel(item);
            return FleetPresetSupport.okJson(false);
        }
        if (build <= 0) return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing build or queueId");
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");
        if (run.isBuilding()) {
            try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
                run.doTerm();
                if (run.isBuilding()) {
                    ABORT_ESCALATOR.schedule(() -> {
                        if (run.isBuilding()) {
                            try (ACLContext ignoredBg = ACL.as2(ACL.SYSTEM2)) {
                                if (run.isBuilding()) run.doKill();
                            } catch (Exception ex) {
                                LOGGER.log(Level.FINE, "Background doKill failed", ex);
                            }
                        }
                    }, 250L, TimeUnit.MILLISECONDS);
                }
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "doAbort failed", ex);
                return FleetPresetSupport.jsonError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Failed to abort build");
            }
        }
        return FleetPresetSupport.okJson(false);
    }

    @GET
    @WebMethod(name = "compare")
    public HttpResponse doCompare(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter(fixEmpty = true) Integer baseBuild,
            @QueryParameter String mode) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || build <= 0) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing job or build");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        }
        wfJob.checkPermission(Item.READ);
        WorkflowRun targetRun = wfJob.getBuildByNumber(build);
        if (targetRun == null) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");
        }
        WorkflowRun baseRun = RunCompareService.resolveBaseline(wfJob, targetRun, baseBuild, mode);
        String ctxPrefix = resolveContextPrefix();
        RunGraphDto targetDto = DownstreamStageAssembler.assembleRunGraph(targetRun, "", 1, 0);
        if (targetDto != null) targetDto.applyContextPrefix(ctxPrefix);
        RunGraphDto baseDto = baseRun != null
                ? DownstreamStageAssembler.assembleRunGraph(baseRun, "", 1, 0) : null;
        if (baseDto != null) baseDto.applyContextPrefix(ctxPrefix);
        net.sf.json.JSONObject payload = RunCompareService.compare(targetDto, baseDto, mode);
        return (req, rsp, node) -> {
            rsp.setContentType("application/json;charset=UTF-8");
            rsp.setHeader("Cache-Control", "no-store");
            rsp.getWriter().write(payload.toString());
        };
    }

    @GET
    @WebMethod(name = "rebuild-params")
    public HttpResponse doRebuildParams(@QueryParameter String job, @QueryParameter int build) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || build <= 0) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing job or build");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        wfJob.checkPermission(Item.READ);
        wfJob.checkPermission(Item.BUILD);
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");
        return FleetRebuildSupport.getRebuildParamsResponse(wfJob, run);
    }

    @POST
    @WebMethod(name = "rebuild")
    public HttpResponse doRebuild(
            @QueryParameter String job,
            @QueryParameter int build,
            @QueryParameter String paramsJson) {
        Jenkins jenkins = Jenkins.get();
        checkRootPermission(jenkins);
        if (job == null || job.isBlank() || build <= 0) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Missing job or build");
        }
        WorkflowJob wfJob = jenkins.getItemByFullName(job, WorkflowJob.class);
        if (wfJob == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Job not found or access denied");
        wfJob.checkPermission(Item.BUILD);
        if (!wfJob.isBuildable()) return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Job is disabled");
        WorkflowRun run = wfJob.getBuildByNumber(build);
        if (run == null) return FleetPresetSupport.jsonError(HttpServletResponse.SC_NOT_FOUND, "Build not found");

        if (paramsJson != null && !paramsJson.isBlank()) {
            return FleetRebuildSupport.rebuildWithParameters(wfJob, run, paramsJson);
        }

        ReplayAction replay = run.getAction(ReplayAction.class);
        if (replay != null && (replay.isRebuildEnabled() || replay.isEnabled()) && replay.getOriginalScript() != null) {
            Queue.Item queuedItem = replay.run2(replay.getOriginalScript(), replay.getOriginalLoadedScripts());
            return FleetPresetSupport.okJson(queuedItem != null);
        }
        List<Action> actions = new ArrayList<>();
        ParametersAction params = run.getAction(ParametersAction.class);
        if (params != null) actions.add(params);
        actions.add(new CauseAction(new Cause.UserIdCause()));
        QueueTaskFuture<WorkflowRun> future = wfJob.scheduleBuild2(0, actions.toArray(new Action[0]));
        return FleetPresetSupport.okJson(future != null);
    }

    @POST
    @WebMethod(name = "replay")
    public HttpResponse doReplay(@QueryParameter String job, @QueryParameter int build) {
        return doRebuild(job, build, null);
    }

    @GET
    @WebMethod(name = "presets")
    public HttpResponse doPresets() {
        checkRootPermission(Jenkins.get());
        return FleetPresetSupport.getPresetsResponse();
    }

    @POST
    @WebMethod(name = "save-preset")
    public HttpResponse doSavePreset(@QueryParameter String name, @QueryParameter String pattern) {
        checkRootPermission(Jenkins.get());
        return FleetPresetSupport.savePreset(name, pattern);
    }

    @POST
    @WebMethod(name = "delete-preset")
    public HttpResponse doDeletePreset(@QueryParameter String id) {
        checkRootPermission(Jenkins.get());
        return FleetPresetSupport.deletePreset(id);
    }

    private static RunGraphDto assembleScopedRun(
            WorkflowRun run,
            WorkflowJob job,
            String rootFolderFullName,
            int maxDepth,
            int maxUpstreamDepth,
            String expectedFp,
            String expectedUid) {
        RunGraphDto graph = DownstreamStageAssembler.assembleRunGraph(run, rootFolderFullName, maxDepth, maxUpstreamDepth);
        if (graph == null) return null;
        boolean canAbort = run.isBuilding() && job.hasPermission(Item.CANCEL);
        boolean canRebuild = !run.isBuilding() && job.hasPermission(Item.BUILD) && job.isBuildable();
        RunGraphDto scoped = graph.withScopeAndPermissions(expectedUid, expectedFp, canAbort, canRebuild);
        scoped.applyContextPrefix(resolveContextPrefix());
        scoped.setHasParams(canRebuild && FleetRebuildSupport.hasOverridableParameters(job));
        ArgoCdService.enrichRun(run, scoped);
        return scoped;
    }

    @GET
    @WebMethod(name = "diagnostics")
    public HttpResponse doDiagnostics(@QueryParameter String format) {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        return FleetDiagnosticsSupport.respond(format, Stapler.getCurrentRequest());
    }

    @GET
    @WebMethod(name = "events")
    public HttpResponse doEvents() {
        checkRootPermission(Jenkins.get());
        String scope = runScope != null
                ? runScope.getParent().getFullName()
                : (jobScope != null ? jobScope.getFullName() : (folder != null ? folder.getFullName() + "/" : ""));
        return FleetPresetSupport.streamEvents(scope);
    }

    private void checkRootPermission(Jenkins jenkins) {
        if (runScope != null) runScope.checkPermission(Item.READ);
        else if (jobScope != null) jobScope.checkPermission(Item.READ);
        else if (folder != null) folder.checkPermission(Item.READ);
        else jenkins.checkPermission(Jenkins.READ);
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        if (cfg != null && !cfg.hasDashboardAccess()) throw HttpResponses.forbidden();
    }

    private static String resolveContextPrefix() {
        StaplerRequest req = Stapler.getCurrentRequest();
        if (req == null) return "";
        String ctx = req.getContextPath();
        return (ctx == null || "/".equals(ctx)) ? "" : ctx;
    }

    private static WorkflowJob resolveReadableJob(
            Jenkins jenkins, Map<String, WorkflowJob> cache, String jobFullName) {
        if (cache.containsKey(jobFullName)) {
            return cache.get(jobFullName);
        }
        WorkflowJob job = jenkins.getItemByFullName(jobFullName, WorkflowJob.class);
        WorkflowJob readable = (job != null && job.hasPermission(Item.READ)) ? job : null;
        cache.put(jobFullName, readable);
        return readable;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
