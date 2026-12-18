package io.jenkins.plugins.fleetstages.index;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.init.InitMilestone;
import hudson.init.Initializer;
import hudson.model.Cause;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Result;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.fleetstages.config.FleetStagesConfiguration;
import io.jenkins.plugins.fleetstages.index.QueueRunCollector.SearchMatcher;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.service.RunMetadataExtractor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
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
    private static final int WARMUP_BUILDS_PER_JOB = 2;
    private static final int MAX_UPSTREAM_KEYS = 2000;
    private static final int MAX_DOWNSTREAM_REFS_PER_PARENT = 20;
    private static final Logger LOGGER = Logger.getLogger(FleetRunIndex.class.getName());
    private static final FleetRunIndex INSTANCE = new FleetRunIndex();

    private final int customCapacity;
    private final Predicate<RunRef> testReadablePredicate;
    private final ConcurrentHashMap<String, FolderRingBuffer> buffersByFolder = new ConcurrentHashMap<>();
    private final Map<String, List<RunRef>> downstreamByUpstream = Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<RunRef>> eldest) {
                    return size() > MAX_UPSTREAM_KEYS;
                }
            });
    private final Set<String> warmedFolders = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Object> folderWarmupLocks = new ConcurrentHashMap<>();
    private final Object warmupLock = new Object();
    private final AtomicBoolean warmedUp = new AtomicBoolean(false);
    private final AtomicBoolean warmupStarted = new AtomicBoolean(false);

    public FleetRunIndex() {
        this.customCapacity = 0;
        this.testReadablePredicate = null;
    }

    public FleetRunIndex(int maxRunsPerFolder) {
        this(maxRunsPerFolder, null);
    }

    FleetRunIndex(int maxRunsPerFolder, Predicate<RunRef> testReadablePredicate) {
        if (maxRunsPerFolder < 1) {
            throw new IllegalArgumentException("maxRunsPerFolder must be >= 1");
        }
        this.customCapacity = maxRunsPerFolder;
        this.testReadablePredicate = testReadablePredicate;
    }

    public static FleetRunIndex get() {
        return INSTANCE;
    }

    /**
     * Immediately trims all folder ring buffers to the current configured capacity (#A8).
     */
    public void trimToCapacity() {
        for (FolderRingBuffer buffer : buffersByFolder.values()) {
            buffer.trimToCapacity();
        }
    }

    public int folderBufferCount() {
        return buffersByFolder.size();
    }

    public int totalBufferedEntries() {
        int total = 0;
        for (FolderRingBuffer buffer : buffersByFolder.values()) {
            total += buffer.size();
        }
        return total;
    }

    public int maxBufferOccupancy() {
        int max = 0;
        for (FolderRingBuffer buffer : buffersByFolder.values()) {
            max = Math.max(max, buffer.size());
        }
        return max;
    }

    public int configuredFolderCapacity() {
        return resolveFolderCapacity();
    }

    public int downstreamIndexSize() {
        return downstreamByUpstream.size();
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
        synchronized (warmupLock) {
            if (warmedUp.get()) return;
            try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
                indexJobsLatestBuilds(jenkins.getAllItems(WorkflowJob.class), 1);
                warmedUp.set(true);
            }
        }
    }

    public void warmupFromFolder(AbstractFolder<?> folder) {
        if (folder == null) return;
        String key = folder.getFullName();
        Object lock = folderWarmupLocks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            if (warmedFolders.contains(key)) return;
            indexJobsLatestBuilds(folder.getAllItems(WorkflowJob.class), WARMUP_BUILDS_PER_JOB);
            warmedFolders.add(key);
        }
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
        String upstreamKey = extractUpstreamKey(run);
        if (upstreamKey != null) {
            synchronized (downstreamByUpstream) {
                List<RunRef> list = downstreamByUpstream.get(upstreamKey);
                if (list != null) {
                    list.removeIf(r -> key.equals(r.getKey()));
                    if (list.isEmpty()) downstreamByUpstream.remove(upstreamKey);
                }
            }
        }
    }

    /**
     * Removes stale ring buffers and cached graphs when a folder or job is deleted (#A10).
     */
    public void onItemDeleted(Item item) {
        if (item == null) {
            return;
        }
        removeByFullName(item.getFullName(), item instanceof AbstractFolder<?>);
    }

    /**
     * Cleans up old path entries and re-indexes moved/renamed jobs or invalidates folder warmup (#A10).
     */
    public void onItemMovedOrRenamed(Item item, String oldFullName) {
        if (item == null) {
            return;
        }
        boolean isFolder = item instanceof AbstractFolder<?>;
        if (oldFullName != null && !oldFullName.isBlank()) {
            removeByFullName(oldFullName, isFolder);
        }
        if (item instanceof WorkflowJob) {
            indexJobsLatestBuilds(Collections.singletonList((WorkflowJob) item), WARMUP_BUILDS_PER_JOB);
        } else if (isFolder) {
            String newKey = item.getFullName();
            warmedFolders.remove(newKey);
            folderWarmupLocks.remove(newKey);
        }
    }

    private void removeByFullName(String fullName, boolean isFolder) {
        if (fullName == null || fullName.isBlank()) {
            return;
        }
        if (isFolder) {
            String childPrefix = fullName + "/";
            buffersByFolder.keySet().removeIf(k -> k.equals(fullName) || k.startsWith(childPrefix));
            warmedFolders.removeIf(k -> k.equals(fullName) || k.startsWith(childPrefix));
            folderWarmupLocks.keySet().removeIf(k -> k.equals(fullName) || k.startsWith(childPrefix));
            for (FolderRingBuffer buffer : buffersByFolder.values()) {
                buffer.removeByPrefix(childPrefix);
            }
            GraphCache.get().invalidateByPrefix(childPrefix);
        } else {
            String runPrefix = fullName + "#";
            for (FolderRingBuffer buffer : buffersByFolder.values()) {
                buffer.removeByPrefix(runPrefix);
            }
            GraphCache.get().invalidateByPrefix(runPrefix);
        }
    }

    /**
     * Returns O(1)-indexed downstream {@link RunRef} entries triggered by {@code upstreamRunKey}
     * ({@code jobFullName#buildNumber}) via {@link Cause.UpstreamCause}.
     */
    public List<RunRef> getDownstreamRefs(String upstreamRunKey) {
        if (upstreamRunKey == null || upstreamRunKey.isBlank()) {
            return Collections.emptyList();
        }
        synchronized (downstreamByUpstream) {
            List<RunRef> list = downstreamByUpstream.get(upstreamRunKey);
            return list != null ? new ArrayList<>(list) : Collections.emptyList();
        }
    }

    /**
     * Returns recent runs inside {@code folder} (or global root if {@code folder == null}),
     * filtered by {@link Item#READ}, optional {@code fpFilter}, {@code statusFilter}, and {@code searchQuery}.
     */
    public List<RunRef> getRecentRuns(
            AbstractFolder<?> folder, String fpFilter, String statusFilter, String searchQuery, int limit) {
        return getRecentRuns(folder, fpFilter, statusFilter, searchQuery, limit, false);
    }

    /**
     * Returns recent runs inside {@code folder}, optionally keeping only the latest build per job.
     */
    public List<RunRef> getRecentRuns(
            AbstractFolder<?> folder, String fpFilter, String statusFilter, String searchQuery,
            int limit, boolean latestPerJob) {
        return getRecentRuns(folder, fpFilter, statusFilter, searchQuery, limit, latestPerJob, null, 0);
    }

    /**
     * Returns sorted {@code "KEY: value"} tags across all indexed runs in {@code folder}
     * (or global root if {@code folder == null}), respecting {@link Item#READ} (#A12).
     */
    public Set<String> getAvailableTags(AbstractFolder<?> folder) {
        String folderKey = folder != null ? folder.getFullName() : "";
        ensureFolderBuffer(folder, folderKey);
        return getAvailableTagsByFolderKey(folderKey);
    }

    Set<String> getAvailableTagsByFolderKey(String folderKey) {
        FolderRingBuffer buffer = buffersByFolder.get(folderKey != null ? folderKey : "");
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (buffer == null || (jenkins == null && testReadablePredicate == null)) {
            return Collections.emptySet();
        }
        Set<String> tags = new TreeSet<>();
        Map<String, WorkflowJob> readableJobs = testReadablePredicate == null ? new HashMap<>() : Collections.emptyMap();
        for (RunRef ref : buffer.snapshot()) {
            if (ref.getTags().isEmpty()) continue;
            if (testReadablePredicate != null) {
                if (!testReadablePredicate.test(ref)) continue;
            } else if (resolveReadableJob(jenkins, readableJobs, ref.getJobFullName()) == null) {
                continue;
            }
            appendFormattedTags(ref.getTags(), tags);
        }
        return tags;
    }

    /**
     * Returns sorted {@code "KEY: value"} tags across indexed runs for a single {@link WorkflowJob},
     * respecting {@link Item#READ} (#A12).
     */
    public Set<String> getAvailableTagsForJob(WorkflowJob job) {
        if (job == null || !job.hasPermission(Item.READ)) {
            return Collections.emptySet();
        }
        String jobFullName = job.getFullName();
        List<String> keys = ancestorFolderKeys(job);
        String folderKey = keys.isEmpty() ? "" : keys.get(0);
        FolderRingBuffer buffer = buffersByFolder.get(folderKey);
        if (buffer == null) {
            return Collections.emptySet();
        }
        Set<String> tags = new TreeSet<>();
        for (RunRef ref : buffer.snapshot()) {
            if (jobFullName.equals(ref.getJobFullName()) && !ref.getTags().isEmpty()) {
                appendFormattedTags(ref.getTags(), tags);
            }
        }
        return tags;
    }

    private static void appendFormattedTags(Map<String, String> source, Set<String> out) {
        for (Map.Entry<String, String> entry : source.entrySet()) {
            out.add(entry.getKey() + ": " + entry.getValue());
        }
    }

    private void ensureFolderBuffer(AbstractFolder<?> folder, String folderKey) {
        if (!warmedUp.get() && !warmedFolders.contains(folderKey) && !buffersByFolder.containsKey(folderKey)) {
            if (folder != null) {
                warmupFromFolder(folder);
            } else {
                ensureWarmedUpAsync();
            }
        }
    }

    /**
     * Returns recent runs inside {@code folder} with optional cursor ({@code beforeStartTime}) and {@code offset}.
     */
    public List<RunRef> getRecentRuns(
            AbstractFolder<?> folder, String fpFilter, String statusFilter, String searchQuery,
            int limit, boolean latestPerJob, Long beforeStartTime, int offset) {
        String folderKey = folder != null ? folder.getFullName() : "";
        ensureFolderBuffer(folder, folderKey);
        return getRecentRunsByFolderKey(
                folderKey, fpFilter, statusFilter, searchQuery, limit, latestPerJob, beforeStartTime, offset);
    }

    List<RunRef> getRecentRunsByFolderKey(
            String rawFolderKey, String fpFilter, String statusFilter, String searchQuery,
            int limit, boolean latestPerJob, Long beforeStartTime, int offset) {
        String folderKey = rawFolderKey != null ? rawFolderKey : "";
        FolderRingBuffer buffer = buffersByFolder.get(folderKey);
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (buffer == null || (jenkins == null && testReadablePredicate == null)) {
            return Collections.emptyList();
        }
        String normFp = normalizeFilter(fpFilter);
        String normStatus = normalizeFilter(statusFilter);
        SearchMatcher matcher = QueueRunCollector.compileSearch(searchQuery);
        int maxResults = Math.max(1, limit);
        int effectiveOffset = Math.max(0, offset);
        long cursor = (beforeStartTime != null && beforeStartTime > 0L) ? beforeStartTime : 0L;

        List<RunRef> snapshot = buffer.snapshot();
        snapshot.sort(RUN_REF_ORDER);

        Map<String, WorkflowJob> readableJobs = testReadablePredicate == null ? new HashMap<>() : Collections.emptyMap();
        Set<String> seenJobs = latestPerJob ? new HashSet<>() : null;
        List<RunRef> matched = new ArrayList<>(Math.min(maxResults, snapshot.size()));
        int skipped = 0;
        boolean needsResort = false;

        for (RunRef ref : snapshot) {
            if (cursor > 0L && (ref.isBuilding() || ref.getStartTimeMillis() >= cursor)) continue;
            String fp = extractFp(folderKey, ref.getJobFullName());
            if (normFp != null && !normFp.equals(fp)) continue;

            if (!ref.isBuilding()) {
                if (normStatus != null && !normStatus.equalsIgnoreCase(ref.getStatus())) continue;
                if (matcher != null && !matcher.matches(ref.getAppName(), fp, ref.getJobFullName(), ref.getBuildNumber(), null, ref.getStatus())) continue;
            }
            if (seenJobs != null && seenJobs.contains(ref.getJobFullName())) continue;

            if (testReadablePredicate != null) {
                if (!testReadablePredicate.test(ref)) continue;
                if (ref.isBuilding()) {
                    if (normStatus != null && !normStatus.equalsIgnoreCase(ref.getStatus())) continue;
                    if (matcher != null && !matcher.matches(ref.getAppName(), fp, ref.getJobFullName(), ref.getBuildNumber(), null, ref.getStatus())) continue;
                }
                if (seenJobs != null) seenJobs.add(ref.getJobFullName());
                if (skipped < effectiveOffset) {
                    skipped++;
                    continue;
                }
                matched.add(ref);
                if (!ref.isBuilding() && matched.size() >= maxResults) {
                    break;
                }
                continue;
            }

            WorkflowJob job = resolveReadableJob(jenkins, readableJobs, ref.getJobFullName());
            WorkflowRun run = job != null ? job.getBuildByNumber(ref.getBuildNumber()) : null;
            if (run == null) continue;

            if (ref.isBuilding()) {
                boolean liveBuilding = run.isBuilding();
                String liveStatus = resolveRunStatus(run);
                if (!liveBuilding) needsResort = true;
                if (normStatus != null && !normStatus.equalsIgnoreCase(liveStatus)) continue;
                if (matcher != null && !matcher.matches(ref.getAppName(), fp, ref.getJobFullName(), ref.getBuildNumber(), null, liveStatus)) continue;
                if (seenJobs != null) seenJobs.add(ref.getJobFullName());
                if (skipped < effectiveOffset) {
                    skipped++;
                    continue;
                }
                matched.add(new RunRef(
                        ref.getKey(), ref.getJobFullName(), ref.getAppName(),
                        ref.getBuildNumber(), run.getStartTimeInMillis(), liveBuilding, liveStatus,
                        RunMetadataExtractor.extractTags(run)));
            } else {
                if (seenJobs != null) seenJobs.add(ref.getJobFullName());
                if (skipped < effectiveOffset) {
                    skipped++;
                    continue;
                }
                matched.add(ref);
                if (matched.size() >= maxResults) {
                    break;
                }
            }
        }

        if (needsResort || matched.size() > maxResults) {
            return sortAndLimit(matched, maxResults);
        }
        return matched;
    }

    /**
     * Returns recent runs for a single {@link WorkflowJob} filtered by {@link Item#READ}, status, and query.
     */
    public List<RunRef> getRecentRunsForJob(
            WorkflowJob job, String statusFilter, String searchQuery, int limit) {
        return getRecentRunsForJob(job, statusFilter, searchQuery, limit, null, 0);
    }

    /**
     * Returns recent runs for a single {@link WorkflowJob} with optional cursor and offset pagination.
     */
    public List<RunRef> getRecentRunsForJob(
            WorkflowJob job, String statusFilter, String searchQuery, int limit,
            Long beforeStartTime, int offset) {
        if (job == null || !job.hasPermission(Item.READ)) {
            return Collections.emptyList();
        }
        String normStatus = normalizeFilter(statusFilter);
        SearchMatcher matcher = QueueRunCollector.compileSearch(searchQuery);
        int maxResults = Math.max(1, limit);
        int effectiveOffset = Math.max(0, offset);
        long cursor = (beforeStartTime != null && beforeStartTime > 0L) ? beforeStartTime : 0L;

        // shortcut: cap per-job scan at 1000 builds to bound disk reads; switch to build-number cursor if deeper history is needed
        int scanCap = Math.min(1000, Math.max((effectiveOffset + maxResults) * 2 + 20, 100));
        List<RunRef> matched = new ArrayList<>();
        int skipped = 0;
        for (WorkflowRun run : job.getBuilds().limit(scanCap)) {
            boolean liveBuilding = run.isBuilding();
            long startMs = run.getStartTimeInMillis();
            if (cursor > 0L && (liveBuilding || startMs >= cursor)) continue;
            String liveStatus = resolveRunStatus(run);
            if (normStatus != null && !normStatus.equalsIgnoreCase(liveStatus)) continue;
            RunRef ref = new RunRef(
                    runKey(run), job.getFullName(), job.getName(),
                    run.getNumber(), startMs, liveBuilding, liveStatus);
            if (matcher != null && !matcher.matches(ref.getAppName(), "", ref.getJobFullName(), ref.getBuildNumber(), null, liveStatus)) continue;
            if (skipped < effectiveOffset) {
                skipped++;
                continue;
            }
            matched.add(ref);
            if (matched.size() >= maxResults && !liveBuilding) break;
        }
        return sortAndLimit(matched, limit);
    }

    private static final Comparator<RunRef> RUN_REF_ORDER = Comparator
            .comparing(RunRef::isBuilding).reversed()
            .thenComparing(Comparator.comparingLong(RunRef::getStartTimeMillis).reversed())
            .thenComparing(Comparator.comparingInt(RunRef::getBuildNumber).reversed());

    private static List<RunRef> sortAndLimit(List<RunRef> matched, int limit) {
        matched.sort(RUN_REF_ORDER);
        int maxResults = Math.max(1, limit);
        return matched.size() > maxResults ? new ArrayList<>(matched.subList(0, maxResults)) : matched;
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

    private int resolveFolderCapacity() {
        if (customCapacity > 0) {
            return customCapacity;
        }
        FleetStagesConfiguration cfg = Jenkins.getInstanceOrNull() != null ? FleetStagesConfiguration.get() : null;
        return cfg != null ? cfg.getMaxRunsPerFolder() : DEFAULT_MAX_RUNS_PER_FOLDER;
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

    private void indexJobsLatestBuilds(List<WorkflowJob> jobs, int maxPerJob) {
        List<IndexedEntry> entries = new ArrayList<>();
        for (WorkflowJob job : jobs) {
            List<String> folderKeys = ancestorFolderKeys(job);
            if (maxPerJob <= 1) {
                WorkflowRun last = job.getLastBuild();
                if (last != null) {
                    RunRef ref = new RunRef(
                            runKey(last), job.getFullName(), job.getName(),
                            last.getNumber(), last.getStartTimeInMillis(), last.isBuilding(), resolveRunStatus(last),
                            RunMetadataExtractor.extractTags(last));
                    entries.add(new IndexedEntry(ref, folderKeys, extractUpstreamKey(last)));
                }
            } else {
                for (WorkflowRun run : job.getBuilds().limit(maxPerJob)) {
                    RunRef ref = new RunRef(
                            runKey(run), job.getFullName(), job.getName(),
                            run.getNumber(), run.getStartTimeInMillis(), run.isBuilding(), resolveRunStatus(run),
                            RunMetadataExtractor.extractTags(run));
                    entries.add(new IndexedEntry(ref, folderKeys, extractUpstreamKey(run)));
                }
            }
        }
        entries.sort(Comparator
                .comparingLong((IndexedEntry e) -> e.ref.getStartTimeMillis())
                .thenComparingInt(e -> e.ref.getBuildNumber()));
        for (IndexedEntry entry : entries) {
            upsertEntry(entry.ref, entry.folderKeys, entry.upstreamKey);
        }
    }

    private void upsertRun(WorkflowRun run) {
        if (run == null || run.getParent() == null) return;
        WorkflowJob job = run.getParent();
        RunRef ref = new RunRef(
                runKey(run), job.getFullName(), job.getName(),
                run.getNumber(), run.getStartTimeInMillis(), run.isBuilding(), resolveRunStatus(run),
                RunMetadataExtractor.extractTags(run));
        upsertEntry(ref, ancestorFolderKeys(job), extractUpstreamKey(run));
    }

    void upsertEntry(RunRef ref, List<String> folderKeys, String upstreamKey) {
        for (String folderKey : folderKeys) {
            buffersByFolder.computeIfAbsent(folderKey, k -> new FolderRingBuffer(this::resolveFolderCapacity)).upsert(ref);
        }
        if (upstreamKey != null) {
            synchronized (downstreamByUpstream) {
                List<RunRef> list = downstreamByUpstream.computeIfAbsent(upstreamKey, k -> new ArrayList<>());
                list.removeIf(r -> ref.getKey().equals(r.getKey()));
                list.add(ref);
                if (list.size() > MAX_DOWNSTREAM_REFS_PER_PARENT) {
                    list.remove(0);
                }
            }
        }
    }

    private static String extractUpstreamKey(WorkflowRun run) {
        Cause.UpstreamCause cause = run.getCause(Cause.UpstreamCause.class);
        if (cause == null || cause.getUpstreamProject() == null) {
            return null;
        }
        return cause.getUpstreamProject() + "#" + cause.getUpstreamBuild();
    }

    private static final class IndexedEntry {
        private final RunRef ref;
        private final List<String> folderKeys;
        private final String upstreamKey;

        private IndexedEntry(RunRef ref, List<String> folderKeys, String upstreamKey) {
            this.ref = ref;
            this.folderKeys = folderKeys;
            this.upstreamKey = upstreamKey;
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
