package io.jenkins.plugins.fleetstages.index;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.model.Cause;
import hudson.model.Item;
import hudson.model.Queue;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.service.RunMetadataExtractor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Helper converting queued {@link WorkflowJob} items into {@link RunGraphDto} entries
 * and compiling substring / {@code regex:} search queries safely with ReDoS protection.
 */
public final class QueueRunCollector {

    private static final int MAX_REGEX_LENGTH = 256;
    private static final int MAX_REGEX_STEPS = 50_000;
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

    private QueueRunCollector() {
    }

    static List<RunGraphDto> collectQueuedRuns(
            AbstractFolder<?> folder,
            WorkflowJob jobScope,
            String fpFilter,
            String statusFilter,
            String searchQuery,
            String urlPrefix) {
        return collectQueuedRuns(folder, jobScope, fpFilter, statusFilter, searchQuery, urlPrefix, null);
    }

    static List<RunGraphDto> collectQueuedRuns(
            AbstractFolder<?> folder,
            WorkflowJob jobScope,
            String fpFilter,
            String statusFilter,
            String searchQuery,
            String urlPrefix,
            String mineUserId) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null) {
            return Collections.emptyList();
        }
        if (mineUserId != null && mineUserId.isEmpty()) {
            return Collections.emptyList();
        }
        String normStatus = normalizeFilter(statusFilter);
        if (normStatus != null && !"QUEUED".equalsIgnoreCase(normStatus)) {
            return Collections.emptyList();
        }
        String normFp = normalizeFilter(fpFilter);
        SearchMatcher matcher = compileSearch(searchQuery);
        String rootFolderFullName = folder != null ? folder.getFullName() : "";

        List<RunGraphDto> queued = new ArrayList<>();
        for (Queue.Item item : jenkins.getQueue().getItems()) {
            if (!(item.task instanceof WorkflowJob)) continue;
            WorkflowJob job = (WorkflowJob) item.task;
            if (!matchesScope(job, folder, jobScope) || !job.hasPermission(Item.READ)) continue;
            if (mineUserId != null && !isStartedByUser(item.getCauses(), mineUserId)) continue;
            String jobFullName = job.getFullName();
            String fp = FleetRunIndex.extractFp(rootFolderFullName, jobFullName);
            if (normFp != null && !normFp.equals(fp)) continue;
            String why = sanitizeSingleLine(item.getWhy(), 160);
            if (matcher != null && !matcher.matches(job.getName(), fp, jobFullName, 0, why, "QUEUED")) continue;

            String relUid = (rootFolderFullName.isEmpty() || !jobFullName.startsWith(rootFolderFullName + "/"))
                    ? jobFullName : jobFullName.substring(rootFolderFullName.length() + 1);
            String uid = relUid + "#q" + item.getId();
            String jobUrl = urlPrefix + "/" + job.getUrl();

            RunGraphDto dto = new RunGraphDto(
                    uid, fp, job.getName(), jobFullName, jobUrl, 0, jobUrl,
                    "QUEUED", false, item.getInQueueSince(),
                    Math.max(0L, System.currentTimeMillis() - item.getInQueueSince()),
                    null, 0, Collections.emptyList());
            dto.setQueued(true);
            dto.setQueueId(item.getId());
            dto.setQueueWhy(why);
            dto.setCauseSummary(extractCauseSummary(item.getCauses()));
            dto.setBuildUser(RunMetadataExtractor.extractBuildUserFromQueueItem(
                    item.getCauses(), item.getAction(hudson.model.ParametersAction.class)));
            dto.setCanAbort(job.hasPermission(Item.CANCEL));
            dto.setCanRebuild(false);
            queued.add(dto);
        }
        return queued;
    }

    static SearchMatcher compileSearch(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        String trimmed = rawQuery.trim();
        if (trimmed.startsWith("apps:")) {
            String body = trimmed.substring("apps:".length());
            Set<String> exactApps = new HashSet<>();
            for (String part : body.split(",")) {
                String clean = part.trim().toLowerCase(Locale.ROOT);
                if (!clean.isEmpty()) {
                    exactApps.add(clean);
                    if (exactApps.size() >= 500) break;
                }
            }
            return exactApps.isEmpty() ? null : new SearchMatcher(null, exactApps, List.of(), List.of(), Set.of());
        }
        if (trimmed.startsWith("regex:")) {
            String body = trimmed.substring("regex:".length());
            if (body.isBlank()) return null;
            if (body.length() > MAX_REGEX_LENGTH) {
                return new SearchMatcher(null, Set.of(), List.of(body.toLowerCase(Locale.ROOT)), List.of(), Set.of());
            }
            try {
                return new SearchMatcher(
                        Pattern.compile(body, Pattern.CASE_INSENSITIVE),
                        Set.of(), List.of(), List.of(), Set.of());
            } catch (PatternSyntaxException ex) {
                return new SearchMatcher(null, Set.of(), List.of(body.toLowerCase(Locale.ROOT)), List.of(), Set.of());
            }
        }
        List<String> positive = new ArrayList<>();
        List<String> excluded = new ArrayList<>();
        Set<String> excludedStatuses = new HashSet<>();
        for (String tok : splitTokens(trimmed)) {
            String lower = tok.toLowerCase(Locale.ROOT);
            if (lower.startsWith("-status:") || lower.startsWith("!status:")) {
                String st = tok.substring(8).trim().toUpperCase(Locale.ROOT);
                if (!st.isEmpty()) excludedStatuses.add(st);
            } else if (lower.startsWith("-tag:")) {
                // Tag exclusions are evaluated against RunGraphDto.tags in FleetStagesRestApi
            } else if (tok.startsWith("!")) {
                String body = tok.substring(1).trim().toLowerCase(Locale.ROOT);
                // !KEY:val is tag-only; plain !term also excludes matching job/app text
                if (!body.isEmpty() && !body.contains(":")) {
                    excluded.add(body);
                }
            } else if (tok.startsWith("-") && tok.length() > 1) {
                excluded.add(tok.substring(1).toLowerCase(Locale.ROOT));
            } else {
                positive.add(lower);
            }
        }
        return new SearchMatcher(null, Set.of(), positive, excluded, excludedStatuses);
    }

    public static List<String> splitTokens(String input) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes && Character.isWhitespace(c)) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    public static boolean isStartedByUser(List<? extends Cause> causes, String userId) {
        if (userId == null || userId.isBlank() || causes == null || causes.isEmpty()) {
            return false;
        }
        for (Cause cause : causes) {
            if (cause instanceof Cause.UserIdCause && userId.equals(((Cause.UserIdCause) cause).getUserId())) {
                return true;
            }
        }
        return false;
    }

    static final class SearchMatcher {
        private final Pattern regex;
        private final Set<String> exactApps;
        private final List<String> positiveTerms;
        private final List<String> excludedTerms;
        private final Set<String> excludedStatuses;

        private SearchMatcher(
                Pattern regex,
                Set<String> exactApps,
                List<String> positiveTerms,
                List<String> excludedTerms,
                Set<String> excludedStatuses) {
            this.regex = regex;
            this.exactApps = exactApps;
            this.positiveTerms = positiveTerms;
            this.excludedTerms = excludedTerms;
            this.excludedStatuses = excludedStatuses;
        }

        boolean matches(String app, String fp, String jobFullName, int buildNumber, String extra) {
            return matches(app, fp, jobFullName, buildNumber, extra, null);
        }

        boolean matches(String app, String fp, String jobFullName, int buildNumber, String extra, String status) {
            if (!exactApps.isEmpty()) {
                return (app != null && exactApps.contains(app.toLowerCase(Locale.ROOT)))
                        || (jobFullName != null && exactApps.contains(jobFullName.toLowerCase(Locale.ROOT)));
            }
            if (regex != null) {
                return safeRegexFind(regex, jobFullName)
                        || safeRegexFind(regex, app)
                        || (fp != null && !fp.isEmpty() && safeRegexFind(regex, fp));
            }
            if (!excludedStatuses.isEmpty() && status != null && excludedStatuses.contains(status.toUpperCase(Locale.ROOT))) {
                return false;
            }
            for (String ex : excludedTerms) {
                if (matchesTerm(ex, app, fp, jobFullName, buildNumber, extra)) {
                    return false;
                }
            }
            for (String pos : positiveTerms) {
                if (!matchesTerm(pos, app, fp, jobFullName, buildNumber, extra)) {
                    return false;
                }
            }
            return true;
        }

        private static boolean matchesTerm(String term, String app, String fp, String jobFullName, int buildNumber, String extra) {
            return app.toLowerCase(Locale.ROOT).contains(term)
                    || (fp != null && fp.toLowerCase(Locale.ROOT).contains(term))
                    || jobFullName.toLowerCase(Locale.ROOT).contains(term)
                    || (buildNumber > 0 && ("#" + buildNumber).contains(term))
                    || (buildNumber == 0 && "queued".contains(term))
                    || (extra != null && extra.toLowerCase(Locale.ROOT).contains(term));
        }
    }

    private static boolean matchesScope(WorkflowJob job, AbstractFolder<?> folder, WorkflowJob jobScope) {
        if (jobScope != null) return job.getFullName().equals(jobScope.getFullName());
        if (folder != null) return job.getFullName().startsWith(folder.getFullName() + "/");
        return true;
    }

    private static String extractCauseSummary(List<Cause> causes) {
        return (causes == null || causes.isEmpty()) ? null : sanitizeSingleLine(causes.get(0).getShortDescription(), 120);
    }

    private static boolean safeRegexFind(Pattern pattern, String input) {
        if (input == null) {
            return false;
        }
        try {
            return pattern.matcher(new BoundedCharSequence(input, MAX_REGEX_STEPS)).find();
        } catch (RegexStepLimitExceeded ex) {
            return false;
        }
    }

    private static final class RegexStepLimitExceeded extends RuntimeException {
    }

    private static final class BoundedCharSequence implements CharSequence {
        private final String delegate;
        private int remaining;

        private BoundedCharSequence(String delegate, int maxSteps) {
            this.delegate = delegate;
            this.remaining = maxSteps;
        }

        @Override
        public int length() {
            return delegate.length();
        }

        @Override
        public char charAt(int index) {
            if (--remaining < 0) {
                throw new RegexStepLimitExceeded();
            }
            return delegate.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new BoundedCharSequence(delegate.substring(start, end), remaining);
        }

        @Override
        public String toString() {
            return delegate;
        }
    }

    public static String sanitizeSingleLine(String raw, int maxLen) {
        if (raw == null) return null;
        String cleaned = WHITESPACE_RUN.matcher(raw.replace('\r', ' ').replace('\n', ' ').trim()).replaceAll(" ");
        if (cleaned.isEmpty()) return null;
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen - 3) + "..." : cleaned;
    }

    private static String normalizeFilter(String value) {
        return (value == null || value.isBlank() || "ALL".equalsIgnoreCase(value.trim())) ? null : value.trim();
    }
}
