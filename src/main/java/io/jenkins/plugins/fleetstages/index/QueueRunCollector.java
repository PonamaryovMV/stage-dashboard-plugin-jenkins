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
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Package-private helper converting queued {@link WorkflowJob} items into {@link RunGraphDto} entries.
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
        String normQuery = (searchQuery != null && !searchQuery.isBlank())
                ? searchQuery.trim().toLowerCase(Locale.ROOT) : null;
        String rootFolderFullName = folder != null ? folder.getFullName() : "";

        List<RunGraphDto> queued = new ArrayList<>();
        for (Queue.Item item : jenkins.getQueue().getItems()) {
            if (!(item.task instanceof WorkflowJob)) {
                continue;
            }
            WorkflowJob job = (WorkflowJob) item.task;
            if (!matchesScope(job, folder, jobScope) || !job.hasPermission(Item.READ)) {
                continue;
            }
            String jobFullName = job.getFullName();
            String fp = FleetRunIndex.extractFp(rootFolderFullName, jobFullName);
            if (normFp != null && !normFp.equals(fp)) {
                continue;
            }
            String why = sanitizeSingleLine(item.getWhy(), 160);
            if (normQuery != null && !matchesQuery(job, fp, why, normQuery)) {
                continue;
            }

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

    private static boolean matchesScope(WorkflowJob job, AbstractFolder<?> folder, WorkflowJob jobScope) {
        if (jobScope != null) {
            return job.getFullName().equals(jobScope.getFullName());
        }
        if (folder != null) {
            return job.getFullName().startsWith(folder.getFullName() + "/");
        }
        return true;
    }

    private static boolean matchesQuery(WorkflowJob job, String fp, String why, String queryLower) {
        return job.getName().toLowerCase(Locale.ROOT).contains(queryLower)
                || fp.toLowerCase(Locale.ROOT).contains(queryLower)
                || job.getFullName().toLowerCase(Locale.ROOT).contains(queryLower)
                || "queued".contains(queryLower)
                || (why != null && why.toLowerCase(Locale.ROOT).contains(queryLower));
    }

    private static String extractCauseSummary(List<Cause> causes) {
        if (causes == null || causes.isEmpty()) {
            return null;
        }
        return sanitizeSingleLine(causes.get(0).getShortDescription(), 120);
    }

    private static String sanitizeSingleLine(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen - 3) + "..." : cleaned;
    }

    private static String normalizeFilter(String value) {
        if (value == null || value.isBlank() || "ALL".equalsIgnoreCase(value.trim())) {
            return null;
        }
        return value.trim();
    }
}
