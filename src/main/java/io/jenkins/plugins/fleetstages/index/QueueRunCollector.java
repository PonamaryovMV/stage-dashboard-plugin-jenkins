package io.jenkins.plugins.fleetstages.index;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import hudson.model.Cause;
import hudson.model.Item;
import hudson.model.Queue;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Package-private helper converting queued {@link WorkflowJob} items into {@link RunGraphDto} entries
 * and compiling substring / {@code regex:} search queries safely.
 */
final class QueueRunCollector {

    private QueueRunCollector() {
    }

    static List<RunGraphDto> collectQueuedRuns(
            AbstractFolder<?> folder,
            WorkflowJob jobScope,
            String fpFilter,
            String statusFilter,
            String searchQuery,
            String urlPrefix) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null) {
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
            String jobFullName = job.getFullName();
            String fp = FleetRunIndex.extractFp(rootFolderFullName, jobFullName);
            if (normFp != null && !normFp.equals(fp)) continue;
            String why = sanitizeSingleLine(item.getWhy(), 160);
            if (matcher != null && !matcher.matches(job.getName(), fp, jobFullName, 0, why)) continue;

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
        if (trimmed.startsWith("regex:")) {
            String body = trimmed.substring("regex:".length());
            if (body.isBlank()) return null;
            try {
                return new SearchMatcher(Pattern.compile(body, Pattern.CASE_INSENSITIVE), body.toLowerCase(Locale.ROOT));
            } catch (PatternSyntaxException ex) {
                return new SearchMatcher(null, body.toLowerCase(Locale.ROOT));
            }
        }
        return new SearchMatcher(null, trimmed.toLowerCase(Locale.ROOT));
    }

    static final class SearchMatcher {
        private final Pattern regex;
        private final String lowerSubstr;

        private SearchMatcher(Pattern regex, String lowerSubstr) {
            this.regex = regex;
            this.lowerSubstr = lowerSubstr;
        }

        boolean matches(String app, String fp, String jobFullName, int buildNumber, String extra) {
            if (regex != null) {
                return regex.matcher(jobFullName).find()
                        || regex.matcher(app).find()
                        || (fp != null && !fp.isEmpty() && regex.matcher(fp).find());
            }
            return app.toLowerCase(Locale.ROOT).contains(lowerSubstr)
                    || (fp != null && fp.toLowerCase(Locale.ROOT).contains(lowerSubstr))
                    || jobFullName.toLowerCase(Locale.ROOT).contains(lowerSubstr)
                    || (buildNumber > 0 && ("#" + buildNumber).contains(lowerSubstr))
                    || (buildNumber == 0 && "queued".contains(lowerSubstr))
                    || (extra != null && extra.toLowerCase(Locale.ROOT).contains(lowerSubstr));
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

    private static String sanitizeSingleLine(String raw, int maxLen) {
        if (raw == null) return null;
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) return null;
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen - 3) + "..." : cleaned;
    }

    private static String normalizeFilter(String value) {
        return (value == null || value.isBlank() || "ALL".equalsIgnoreCase(value.trim())) ? null : value.trim();
    }
}
