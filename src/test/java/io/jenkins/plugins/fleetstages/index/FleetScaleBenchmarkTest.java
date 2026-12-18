package io.jenkins.plugins.fleetstages.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.runners.Enclosed;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

/**
 * Scalability and memory-bound benchmark (#A69): 100 folders x 300 {@link RunRef}s (with 45,000 total inserts
 * verifying ring-buffer eviction), parameterized filters (unfiltered, {@code latestPerJob}, FP+status,
 * ReDoS-safe {@code regex:}, {@code apps:} + tags), and parallel readers/writers asserting {@code < 15 ms} latency.
 */
@RunWith(Enclosed.class)
public class FleetScaleBenchmarkTest {

    private static final int FOLDER_COUNT = 100;
    private static final int MAX_RUNS_PER_FOLDER = 300;
    private static final int INSERTS_PER_FOLDER = 450;
    private static final double MAX_ALLOWED_P95_MS = 15.0;

    static FleetRunIndex buildPopulatedIndex(int insertsPerFolder) {
        FleetRunIndex index = new FleetRunIndex(MAX_RUNS_PER_FOLDER, ref -> true);
        String[] statuses = {"SUCCESS", "FAILED", "UNSTABLE", "ABORTED"};
        Map<String, String> prodTags = Map.of("ENV", "prod", "TIER", "backend");
        Map<String, String> stageTags = Map.of("ENV", "staging", "TIER", "gateway");

        for (int f = 0; f < FOLDER_COUNT; f++) {
            String folderKey = String.format(Locale.ROOT, "AC-%03d", f);
            List<String> folderKeys = List.of(folderKey);
            for (int i = 1; i <= insertsPerFolder; i++) {
                String fp = "FP-" + (i % 5);
                String app = String.format(Locale.ROOT, "svc-%02d", i % 20);
                String jobFullName = folderKey + "/" + fp + "/" + app;
                boolean building = (i == insertsPerFolder);
                String status = building ? "RUNNING" : statuses[i % statuses.length];
                Map<String, String> tags = (i % 2 == 0) ? prodTags : stageTags;
                RunRef ref = new RunRef(
                        jobFullName + "#" + i,
                        jobFullName,
                        app,
                        i,
                        1_700_000_000_000L + (i * 1_000L),
                        building,
                        status,
                        tags);
                String upstream = (i % 10 == 0) ? (folderKey + "/FP-0/orchestrator#" + (i / 10)) : null;
                index.upsertEntry(ref, folderKeys, upstream);
            }
        }
        return index;
    }

    @RunWith(Parameterized.class)
    public static class ParameterizedQueryLatencyTest {

        private static FleetRunIndex sharedIndex;

        private final String scenario;
        private final String fpFilter;
        private final String statusFilter;
        private final String searchQuery;
        private final boolean latestPerJob;
        private final boolean includeTagsLookup;

        public ParameterizedQueryLatencyTest(
                String scenario,
                String fpFilter,
                String statusFilter,
                String searchQuery,
                boolean latestPerJob,
                boolean includeTagsLookup) {
            this.scenario = scenario;
            this.fpFilter = fpFilter;
            this.statusFilter = statusFilter;
            this.searchQuery = searchQuery;
            this.latestPerJob = latestPerJob;
            this.includeTagsLookup = includeTagsLookup;
        }

        @Parameters(name = "{0}")
        public static Collection<Object[]> scenarios() {
            return List.of(
                    new Object[] {"unfiltered_page", null, null, null, false, false},
                    new Object[] {"latest_per_job", null, null, null, true, false},
                    new Object[] {"fp_and_failed_status", "FP-1", "FAILED", null, false, false},
                    new Object[] {"redos_safe_regex", null, null, "regex:svc-(0[5-9]|1[0-5])", false, false},
                    new Object[] {"exact_apps_and_tags", null, null, "apps:svc-01,svc-07,svc-12", false, true});
        }

        @BeforeClass
        public static void initSharedIndex() {
            sharedIndex = buildPopulatedIndex(INSERTS_PER_FOLDER);
            assertEquals(FOLDER_COUNT, sharedIndex.folderBufferCount());
            assertEquals(MAX_RUNS_PER_FOLDER, sharedIndex.maxBufferOccupancy());
            assertEquals(FOLDER_COUNT * MAX_RUNS_PER_FOLDER, sharedIndex.totalBufferedEntries());
        }

        @Test
        public void queryLatencyStaysUnder15MillisAtScale() {
            // JIT warm-up
            for (int w = 0; w < 20; w++) {
                String folderKey = String.format(Locale.ROOT, "AC-%03d", w % FOLDER_COUNT);
                List<RunRef> warm = sharedIndex.getRecentRunsByFolderKey(
                        folderKey, fpFilter, statusFilter, searchQuery, 25, latestPerJob, null, 0);
                assertFalse("Warmup results must not be empty for " + scenario, warm.isEmpty());
                if (includeTagsLookup) {
                    Set<String> tags = sharedIndex.getAvailableTagsByFolderKey(folderKey);
                    assertTrue(tags.contains("ENV: prod"));
                }
            }

            long[] samplesNanos = new long[FOLDER_COUNT];
            for (int f = 0; f < FOLDER_COUNT; f++) {
                String folderKey = String.format(Locale.ROOT, "AC-%03d", f);
                long t0 = System.nanoTime();
                List<RunRef> result = sharedIndex.getRecentRunsByFolderKey(
                        folderKey, fpFilter, statusFilter, searchQuery, 25, latestPerJob, null, 0);
                if (includeTagsLookup) {
                    Set<String> tags = sharedIndex.getAvailableTagsByFolderKey(folderKey);
                    assertFalse(tags.isEmpty());
                }
                samplesNanos[f] = System.nanoTime() - t0;
                assertFalse("Expected matches in " + folderKey + " for " + scenario, result.isEmpty());
                assertTrue(result.size() <= 25);
            }

            Arrays.sort(samplesNanos);
            double p50Ms = samplesNanos[49] / 1_000_000.0;
            double p95Ms = samplesNanos[94] / 1_000_000.0;
            assertTrue(
                    String.format(Locale.ROOT, "[%s] Expected p50 < %.1f ms, got %.3f ms", scenario, MAX_ALLOWED_P95_MS, p50Ms),
                    p50Ms < MAX_ALLOWED_P95_MS);
            assertTrue(
                    String.format(Locale.ROOT, "[%s] Expected p95 < %.1f ms, got %.3f ms", scenario, MAX_ALLOWED_P95_MS, p95Ms),
                    p95Ms < MAX_ALLOWED_P95_MS);
        }
    }

    public static class ConcurrentScaleAndMemoryBoundTest {

        @Test
        public void concurrentReadersAndWritersKeepConstantCapacityAndSub15MsLatency() throws Exception {
            FleetRunIndex index = buildPopulatedIndex(MAX_RUNS_PER_FOLDER);
            assertEquals(FOLDER_COUNT * MAX_RUNS_PER_FOLDER, index.totalBufferedEntries());

            int readerThreads = 6;
            int writerThreads = 2;
            ExecutorService pool = Executors.newFixedThreadPool(readerThreads + writerThreads);
            CountDownLatch startGate = new CountDownLatch(1);
            List<Future<double[]>> readerFutures = new ArrayList<>();
            List<Future<Void>> writerFutures = new ArrayList<>();

            try {
                for (int w = 0; w < writerThreads; w++) {
                    final int writerId = w;
                    writerFutures.add(pool.submit(() -> {
                        startGate.await(5, TimeUnit.SECONDS);
                        Map<String, String> tags = Map.of("ENV", "prod", "WRITER", String.valueOf(writerId));
                        for (int op = 0; op < 500; op++) {
                            int f = (op + writerId * 17) % FOLDER_COUNT;
                            String folderKey = String.format(Locale.ROOT, "AC-%03d", f);
                            int buildNo = MAX_RUNS_PER_FOLDER + 1 + writerId * 1000 + op;
                            String app = String.format(Locale.ROOT, "svc-%02d", op % 20);
                            String job = folderKey + "/FP-" + (op % 5) + "/" + app;
                            RunRef ref = new RunRef(
                                    job + "#" + buildNo, job, app, buildNo,
                                    1_700_010_000_000L + buildNo, false,
                                    (op % 3 == 0) ? "FAILED" : "SUCCESS", tags);
                            index.upsertEntry(ref, List.of(folderKey), null);
                        }
                        index.trimToCapacity();
                        return null;
                    }));
                }

                for (int r = 0; r < readerThreads; r++) {
                    final int readerId = r;
                    readerFutures.add(pool.submit((Callable<double[]>) () -> {
                        startGate.await(5, TimeUnit.SECONDS);
                        int iterations = 120;
                        long[] durations = new long[iterations];
                        for (int i = 0; i < iterations; i++) {
                            String folderKey = String.format(Locale.ROOT, "AC-%03d", (i + readerId * 13) % FOLDER_COUNT);
                            String query = (i % 2 == 0) ? "regex:svc-(0[1-9]|1[0-2])" : null;
                            String status = (i % 3 == 0) ? "FAILED" : null;
                            long t0 = System.nanoTime();
                            List<RunRef> res = index.getRecentRunsByFolderKey(
                                    folderKey, null, status, query, 20, (i % 4 == 0), null, 0);
                            if (i % 5 == 0) {
                                index.getAvailableTagsByFolderKey(folderKey);
                            }
                            durations[i] = System.nanoTime() - t0;
                            assertFalse(res.isEmpty());
                        }
                        Arrays.sort(durations);
                        return new double[] {
                            durations[iterations / 2] / 1_000_000.0,
                            durations[(iterations * 95) / 100] / 1_000_000.0
                        };
                    }));
                }

                startGate.countDown();
                for (Future<Void> wf : writerFutures) {
                    wf.get(15, TimeUnit.SECONDS);
                }
                for (Future<double[]> rf : readerFutures) {
                    double[] p50p95 = rf.get(15, TimeUnit.SECONDS);
                    assertTrue("Concurrent reader p50 exceeded 15ms: " + p50p95[0], p50p95[0] < MAX_ALLOWED_P95_MS);
                    assertTrue("Concurrent reader p95 exceeded 15ms: " + p50p95[1], p50p95[1] < MAX_ALLOWED_P95_MS);
                }

                // Ring buffers must remain strictly bounded at 100 x 300 = 30,000 entries
                assertEquals(FOLDER_COUNT, index.folderBufferCount());
                assertEquals(MAX_RUNS_PER_FOLDER, index.maxBufferOccupancy());
                assertEquals(FOLDER_COUNT * MAX_RUNS_PER_FOLDER, index.totalBufferedEntries());
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
