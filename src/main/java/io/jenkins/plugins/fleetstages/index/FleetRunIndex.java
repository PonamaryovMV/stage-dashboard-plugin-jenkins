package io.jenkins.plugins.fleetstages.index;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.init.InitMilestone;
import hudson.init.Initializer;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Result;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.index.QueueRunCollector.SearchMatcher;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Thread-safe bounded ring-buffer index of recent {@link WorkflowRun} references per folder.
 * Updated in O(1) by {@link FleetRunListener} and warmed asynchronously on startup.
 */
public class FleetRunIndex {

    public static final int DEFAULT_MAX_RUNS_PER_FOLDER = 300;
    private static final int WARMUP_BUILDS_PER_JOB = 3;
    private static final Logger LOGGER = Logger.getLogger(FleetRunIndex.class.getName());
    private static final FleetRunIndex INSTANCE = new FleetRunIndex();

    private final int maxRunsPerFolder;
    private final ConcurrentHashMap<String, FolderRingBuffer> buffersByFolder = new ConcurrentHashMap<>();
    private final Set<String> warmedFolders = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean warmedUp = new AtomicBoolean(false);
    private final AtomicBoolean warmupStarted = new AtomicBoolean(false);

    public FleetRunIndex() {
        this(DEFAULT_MAX_RUNS_PER_FOLDER);
    }

    public FleetRunIndex(int maxRunsPerFolder) {
        if (maxRunsPerFolder < 1) {
            throw new IllegalArgumentException("maxRunsPerFolder must be >= 1");
        }
        this.maxRunsPerFolder = maxRunsPerFolder;
    }

    public static FleetRunIndex get() {
        return INSTANCE;
    }

    @Initializer(after = InitMilestone.JOB_LOADED)
    public static void onJenkinsLoaded() {
        get().ensureWarmedUpAsync();
    }

    public static String runKey(WorkflowRun run) {
        return (run == null || run.getParent() == null) ? "" : run.getParent().getFullName() + "#" + run.getNumber();
    }

    public static String resolveRunStatus(WorkflowRun run) {
        if (run == null) return "SUCCESS";
        if (run.isBuilding()) return "RUNNING";
        Result result = run.getResult();
        if (result == null || Result.SUCCESS.equals(result)) return "SUCCESS";
        if (Result.UNSTABLE.equals(result)) return "UNSTABLE";
        return (Result.ABORTED.equals(result) || Result.NOT_BUILT.equals(result)) ? "ABORTED" : "FAILED";
    }

    /**
     * Extracts the first child folder segment under {@code rootFolderFullName} (the FP name).
     */
    public static String extractFp(String rootFolderFullName, String jobFullName) {
        if (jobFullName == null || jobFullName.isEmpty()) {
            return "";
        }
        String rel;
        if (rootFolderFullName == null || rootFolderFullName.isEmpty()) {
            rel = jobFullName;
        } else {
            String prefix = rootFolderFullName + "/";
            if (!jobFullName.startsWith(prefix)) {
                return "";
            }
            rel = jobFullName.substring(prefix.length());
        }
        int slash = rel.indexOf('/');
        return slash > 0 ? rel.substring(0, slash) : "";
    }

    public boolean isWarmedUp() {
        return warmedUp.get();
    }

    public void ensureWarmedUpAsync() {
        if (warmedUp.get() || !warmupStarted.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                warmupSync();
            } catch (RuntimeException ex) {
                LOGGER.log(Level.WARNING, "Background warmup of FleetRunIndex failed", ex);
            }
        }, "fleet-stages-index-warmup");
        thread.setDaemon(true);
        thread.start();
    }

    public void warmupSync() {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null) return;
        try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
            indexJobsLatestBuilds(jenkins.getAllItems(WorkflowJob.class));
            warmedUp.set(true);
        }
    }

    public void warmupFromFolder(AbstractFolder<?> folder) {
        if (folder == null) return;
        indexJobsLatestBuilds(folder.getAllItems(WorkflowJob.class));
        warmedFolders.add(folder.getFullName());
    }

    public void onRunStarted(WorkflowRun run) { upsertRun(run); }

    public void onRunCompleted(WorkflowRun run) { upsertRun(run); }

    public void onRunDeleted(WorkflowRun run) {
        if (run == null || run.getParent() == null) return;
        String key = runKey(run);
        for (String folderKey : ancestorFolderKeys(run.getParent())) {
            FolderRingBuffer buffer = buffersByFolder.get(folderKey);
            if (buffer != null) buffer.remove(key);
        }
    }

    /**
     * Returns recent runs inside {@code folder} (or global root if {@code folder == null}),
     * filtered by {@link Item#READ}, optional {@code fpFilter}, {@code statusFilter}, and {@code searchQuery}.
     */
    public List<RunRef> getRecentRuns(
            AbstractFolder<?> folder, String fpFilter, String statusFilter, String searchQuery, int limit) {
        String folderKey = folder != null ? folder.getFullName() : "";
        if (!warmedUp.get() && !warmedFolders.contains(folderKey) && !buffersByFolder.containsKey(folderKey)) {
            if (folder != null) warmupFromFolder(folder); else warmupSync();
        }
        FolderRingBuffer buffer = buffersByFolder.get(folderKey);
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (buffer == null || jenkins == null) {
            return Collections.emptyList();
        }
        String normFp = normalizeFilter(fpFilter);
        String normStatus = normalizeFilter(statusFilter);
        SearchMatcher matcher = QueueRunCollector.compileSearch(searchQuery);

        List<RunRef> matched = new ArrayList<>();
        for (RunRef ref : buffer.snapshot()) {
            WorkflowJob job = jenkins.getItemByFullName(ref.getJobFullName(), WorkflowJob.class);
            WorkflowRun run = (job != null && job.hasPermission(Item.READ)) ? job.getBuildByNumber(ref.getBuildNumber()) : null;
            if (run == null) continue;
            String fp = extractFp(folderKey, ref.getJobFullName());
            if (normFp != null && !normFp.equals(fp)) continue;
            boolean liveBuilding = run.isBuilding();
            String liveStatus = resolveRunStatus(run);
            if (normStatus != null && !normStatus.equalsIgnoreCase(liveStatus)) continue;
            if (matcher != null && !matcher.matches(ref.getAppName(), fp, ref.getJobFullName(), ref.getBuildNumber(), null, liveStatus)) continue;
            matched.add(new RunRef(
                    ref.getKey(), ref.getJobFullName(), ref.getAppName(),
                    ref.getBuildNumber(), run.getStartTimeInMillis(), liveBuilding, liveStatus));
        }

        return sortAndLimit(matched, limit);
    }

    /**
     * Returns recent runs for a single {@link WorkflowJob} filtered by {@link Item#READ}, status, and query.
     */
    public List<RunRef> getRecentRunsForJob(
            WorkflowJob job, String statusFilter, String searchQuery, int limit) {
        if (job == null || !job.hasPermission(Item.READ)) {
            return Collections.emptyList();
        }
        String normStatus = normalizeFilter(statusFilter);
        SearchMatcher matcher = QueueRunCollector.compileSearch(searchQuery);
        int maxResults = Math.max(1, limit);

        List<RunRef> matched = new ArrayList<>();
        for (WorkflowRun run : job.getBuilds().limit(Math.max(maxResults * 2, 50))) {
            boolean liveBuilding = run.isBuilding();
            String liveStatus = resolveRunStatus(run);
            if (normStatus != null && !normStatus.equalsIgnoreCase(liveStatus)) continue;
            RunRef ref = new RunRef(
                    runKey(run), job.getFullName(), job.getName(),
                    run.getNumber(), run.getStartTimeInMillis(), liveBuilding, liveStatus);
            if (matcher != null && !matcher.matches(ref.getAppName(), "", ref.getJobFullName(), ref.getBuildNumber(), null, liveStatus)) continue;
            matched.add(ref);
            if (matched.size() >= maxResults && !liveBuilding) break;
        }
        return sortAndLimit(matched, limit);
    }

    private static List<RunRef> sortAndLimit(List<RunRef> matched, int limit) {
        matched.sort(Comparator
                .comparing(RunRef::isBuilding).reversed()
                .thenComparing(Comparator.comparingLong(RunRef::getStartTimeMillis).reversed())
                .thenComparing(Comparator.comparingInt(RunRef::getBuildNumber).reversed()));
        int maxResults = Math.max(1, limit);
        return matched.size() > maxResults ? new ArrayList<>(matched.subList(0, maxResults)) : matched;
    }

    /**
     * Returns queued {@link WorkflowJob} items matching scope, RBAC, and active filters.
     */
    public List<RunGraphDto> getQueuedRuns(
            AbstractFolder<?> folder, WorkflowJob jobScope,
            String fpFilter, String statusFilter, String searchQuery, String urlPrefix) {
        return QueueRunCollector.collectQueuedRuns(folder, jobScope, fpFilter, statusFilter, searchQuery, urlPrefix, null);
    }

    public List<RunGraphDto> getQueuedRuns(
            AbstractFolder<?> folder, WorkflowJob jobScope,
            String fpFilter, String statusFilter, String searchQuery, String urlPrefix, String mineUserId) {
        return QueueRunCollector.collectQueuedRuns(folder, jobScope, fpFilter, statusFilter, searchQuery, urlPrefix, mineUserId);
    }

    /**
     * Lists direct child folder names visible to the current user ({@link Item#READ}).
     */
    public List<String> getChildFolderNames(AbstractFolder<?> folder) {
        if (folder != null) {
            return collectReadableFolderNames(folder.getItems());
        }
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        return jenkins != null ? collectReadableFolderNames(jenkins.getItems()) : Collections.emptyList();
    }

    private static List<String> collectReadableFolderNames(Iterable<? extends Item> items) {
        List<String> names = new ArrayList<>();
        for (Item item : items) {
            if (item instanceof AbstractFolder<?> && item.hasPermission(Item.READ)) names.add(item.getName());
        }
        Collections.sort(names);
        return names;
    }

    private void indexJobsLatestBuilds(List<WorkflowJob> jobs) {
        List<WorkflowRun> runs = new ArrayList<>();
        for (WorkflowJob job : jobs) {
            for (WorkflowRun run : job.getBuilds().limit(WARMUP_BUILDS_PER_JOB)) runs.add(run);
        }
        runs.sort(Comparator.comparingLong(WorkflowRun::getStartTimeInMillis).thenComparingInt(WorkflowRun::getNumber));
        for (WorkflowRun run : runs) upsertRun(run);
    }

    private void upsertRun(WorkflowRun run) {
        if (run == null || run.getParent() == null) return;
        WorkflowJob job = run.getParent();
        RunRef ref = new RunRef(
                runKey(run), job.getFullName(), job.getName(),
                run.getNumber(), run.getStartTimeInMillis(), run.isBuilding(), resolveRunStatus(run));
        for (String folderKey : ancestorFolderKeys(job)) {
            buffersByFolder.computeIfAbsent(folderKey, k -> new FolderRingBuffer(maxRunsPerFolder)).upsert(ref);
        }
    }

    private static List<String> ancestorFolderKeys(WorkflowJob job) {
        List<String> keys = new ArrayList<>();
        ItemGroup<?> parent = job.getParent();
        while (parent != null) {
            if (parent instanceof AbstractFolder<?>) {
                keys.add(((AbstractFolder<?>) parent).getFullName());
                parent = ((AbstractFolder<?>) parent).getParent();
            } else {
                if (parent instanceof Jenkins) keys.add("");
                break;
            }
        }
        return keys;
    }

    private static String normalizeFilter(String value) {
        return (value == null || value.isBlank() || "ALL".equalsIgnoreCase(value.trim())) ? null : value.trim();
    }
}
