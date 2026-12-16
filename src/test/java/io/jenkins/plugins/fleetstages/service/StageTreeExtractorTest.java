package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.cloudbees.hudson.plugins.folder.Folder;
import hudson.model.Result;
import io.jenkins.plugins.fleetstages.model.ParallelBranchDto;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

/**
 * Integration tests for {@link StageTreeExtractor} using real {@link CpsFlowDefinition} pipelines.
 */
public class StageTreeExtractorTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    @Test
    public void extractsDeclarativeMultiStagePipelineWithoutSyntheticStages() throws Exception {
        Folder ac = j.createProject(Folder.class, "AC");
        Folder fp = ac.createProject(Folder.class, "FP-Payments");
        WorkflowJob job = fp.createProject(WorkflowJob.class, "payments-api");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('Checkout') { steps { echo 'checkout' } }\n"
                        + "    stage('HELM') { steps { echo 'helm' } }\n"
                        + "    stage('Build') { steps { echo 'build' } }\n"
                        + "    stage('Verify limits') { steps { echo 'verify' } }\n"
                        + "    stage('UnitTest') { steps { echo 'test' } }\n"
                        + "  }\n"
                        + "  post {\n"
                        + "    always { echo 'post cleanup' }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        RunGraphDto graph = StageTreeExtractor.extractRunGraph(run, "AC");

        assertEquals("FP-Payments/payments-api#1", graph.getUid());
        assertEquals("FP-Payments", graph.getFp());
        assertEquals("payments-api", graph.getApp());
        assertEquals("SUCCESS", graph.getStatus());
        assertFalse(graph.isBuilding());
        assertTrue(graph.getDurationMillis() >= 0);

        List<StageNodeDto> stages = graph.getStages();
        assertEquals(
                List.of("Checkout", "HELM", "Build", "Verify limits", "UnitTest", "Post Actions"),
                stages.stream().map(StageNodeDto::getName).collect(Collectors.toList()));
        assertEquals(
                List.of("git", "helm", "build", "verify", "unittest", "default"),
                stages.stream().map(StageNodeDto::getIconHint).collect(Collectors.toList()));
        for (StageNodeDto stage : stages) {
            assertEquals("SUCCESS", stage.getStatus());
            assertTrue(stage.getDurationMillis() >= 0);
            assertFalse(stage.getName().startsWith("Declarative:"));
            assertNull(stage.getErrorSummary());
            assertNotNull(stage.getNodeId());
        }
    }

    @Test
    public void extractsConditionalSkippedStageViaStageTagsMetadata() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "skipped-stage-job");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('Checkout') { steps { echo 'ok' } }\n"
                        + "    stage('Deploy Prod') {\n"
                        + "      when { expression { false } }\n"
                        + "      steps { echo 'never executed' }\n"
                        + "    }\n"
                        + "    stage('Notify') { steps { echo 'done' } }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        Map<String, StageNodeDto> byName = toMap(StageTreeExtractor.extractStages(run));

        assertEquals("SUCCESS", byName.get("Checkout").getStatus());
        assertEquals("SKIPPED", byName.get("Deploy Prod").getStatus());
        assertEquals("SUCCESS", byName.get("Notify").getStatus());
    }

    @Test
    public void extractsUnstableStageWithErrorSummary() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "unstable-stage-job");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('Checkout') { steps { echo 'ok' } }\n"
                        + "    stage('Quality Gate') {\n"
                        + "      steps { unstable('Coverage 76% < 80%') }\n"
                        + "    }\n"
                        + "    stage('Notify') { steps { echo 'done' } }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatus(Result.UNSTABLE, job.scheduleBuild2(0));
        Map<String, StageNodeDto> byName = toMap(StageTreeExtractor.extractStages(run));

        assertEquals("SUCCESS", byName.get("Checkout").getStatus());
        assertNull(byName.get("Checkout").getErrorSummary());

        StageNodeDto gate = byName.get("Quality Gate");
        assertEquals("UNSTABLE", gate.getStatus());
        assertEquals("Coverage 76% < 80%", gate.getErrorSummary());

        assertEquals("SUCCESS", byName.get("Notify").getStatus());
    }

    @Test
    public void extractsFailedStageWithoutLeakingErrorToEarlierSucceededStages() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "failed-stage-job");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('Checkout') { steps { echo 'ok' } }\n"
                        + "    stage('Build') { steps { echo 'ok' } }\n"
                        + "    stage('SCA') {\n"
                        + "      steps { error('HTTP 504 SonarQube timeout') }\n"
                        + "    }\n"
                        + "    stage('UnitTest') { steps { echo 'after failure' } }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0));
        Map<String, StageNodeDto> byName = toMap(StageTreeExtractor.extractStages(run));

        assertEquals("SUCCESS", byName.get("Checkout").getStatus());
        assertNull(byName.get("Checkout").getErrorSummary());

        assertEquals("SUCCESS", byName.get("Build").getStatus());
        assertNull(byName.get("Build").getErrorSummary());

        StageNodeDto sca = byName.get("SCA");
        assertEquals("FAILED", sca.getStatus());
        assertEquals("HTTP 504 SonarQube timeout", sca.getErrorSummary());

        assertEquals("SKIPPED", byName.get("UnitTest").getStatus());
    }

    @Test
    public void extractsParallelBranchStages() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "parallel-stage-job");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('Checkout') { steps { echo 'ok' } }\n"
                        + "    stage('Parallel Checks') {\n"
                        + "      parallel {\n"
                        + "        stage('UnitTest') { steps { echo 'unit ok' } }\n"
                        + "        stage('Lint') { steps { echo 'lint ok' } }\n"
                        + "      }\n"
                        + "    }\n"
                        + "    stage('Argo Deploy') { steps { echo 'deployed' } }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        List<StageNodeDto> stages = StageTreeExtractor.extractStages(run);

        // Parallel branches must be grouped under 'Parallel Checks', not flattened onto the trunk
        assertEquals(
                List.of("Checkout", "Parallel Checks", "Argo Deploy"),
                stages.stream().map(StageNodeDto::getName).collect(Collectors.toList()));

        Map<String, StageNodeDto> byName = toMap(stages);
        assertFalse(byName.containsKey("UnitTest"));
        assertFalse(byName.containsKey("Lint"));

        StageNodeDto parallelChecks = byName.get("Parallel Checks");
        List<ParallelBranchDto> branches = parallelChecks.getParallelBranches();
        assertEquals(2, branches.size());
        assertEquals(
                List.of("UnitTest", "Lint"),
                branches.stream().map(ParallelBranchDto::getName).collect(Collectors.toList()));

        Map<String, ParallelBranchDto> branchByName = branches.stream()
                .collect(Collectors.toMap(ParallelBranchDto::getName, b -> b));
        StageNodeDto unitStage = branchByName.get("UnitTest").getStages().get(0);
        assertEquals("UnitTest", unitStage.getName());
        assertEquals("SUCCESS", unitStage.getStatus());
        assertEquals("unittest", unitStage.getIconHint());

        StageNodeDto lintStage = branchByName.get("Lint").getStages().get(0);
        assertEquals("Lint", lintStage.getName());
        assertEquals("SUCCESS", lintStage.getStatus());
        assertEquals("verify", lintStage.getIconHint());

        assertEquals(2, parallelChecks.toJson().getJSONArray("parallelBranches").size());
    }

    @Test
    public void extractsNestedParallelBranchesWithSequentialBuildAndScaDownstream() throws Exception {
        WorkflowJob scaJob = j.createProject(WorkflowJob.class, "secure-helm");
        scaJob.setDefinition(new CpsFlowDefinition(
                "stage('Trivy Scan') { echo 'scan ok' }\n",
                true));

        WorkflowJob job = j.createProject(WorkflowJob.class, "nested-parallel-job");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('Build SCA SAST') {\n"
                        + "      parallel {\n"
                        + "        stage('Build') {\n"
                        + "          steps {\n"
                        + "            script {\n"
                        + "              def tasks = [:]\n"
                        + "              ['apiservice', 'dbmigrator'].each { img ->\n"
                        + "                tasks[img] = {\n"
                        + "                  stage(\"Build: ${img}\") { echo \"build ${img}\" }\n"
                        + "                  stage(\"SCA: ${img}\") { build job: 'secure-helm', wait: true }\n"
                        + "                }\n"
                        + "              }\n"
                        + "              parallel tasks\n"
                        + "            }\n"
                        + "          }\n"
                        + "        }\n"
                        + "        stage('SAST') { steps { echo 'sast ok' } }\n"
                        + "      }\n"
                        + "    }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        RunGraphDto graph = DownstreamStageAssembler.assembleRunGraph(run, "", 2);
        assertEquals(1, graph.getStages().size());

        StageNodeDto top = graph.getStages().get(0);
        assertEquals("Build SCA SAST", top.getName());
        assertEquals(2, top.getParallelBranches().size());

        Map<String, ParallelBranchDto> topBranches = top.getParallelBranches().stream()
                .collect(Collectors.toMap(ParallelBranchDto::getName, b -> b));
        StageNodeDto buildStage = topBranches.get("Build").getStages().get(0);
        assertEquals("Build", buildStage.getName());
        assertEquals(2, buildStage.getParallelBranches().size());

        Map<String, ParallelBranchDto> imgBranches = buildStage.getParallelBranches().stream()
                .collect(Collectors.toMap(ParallelBranchDto::getName, b -> b));
        List<StageNodeDto> apiStages = imgBranches.get("apiservice").getStages();
        assertEquals(List.of("Build: apiservice", "SCA: apiservice"),
                apiStages.stream().map(StageNodeDto::getName).collect(Collectors.toList()));
        assertEquals(1, apiStages.get(1).getDownstream().size());
        assertEquals("secure-helm", apiStages.get(1).getDownstream().get(0).getJobFullName());
        assertEquals("sca", apiStages.get(1).getIconHint());

        List<StageNodeDto> dbStages = imgBranches.get("dbmigrator").getStages();
        assertEquals(List.of("Build: dbmigrator", "SCA: dbmigrator"),
                dbStages.stream().map(StageNodeDto::getName).collect(Collectors.toList()));
        assertEquals(1, dbStages.get(1).getDownstream().size());
    }

    @Test
    public void caughtErrorInUnstableStageDoesNotMarkStageFailed() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "caught-error-unstable-job");
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n"
                        + "  agent none\n"
                        + "  stages {\n"
                        + "    stage('CatchError Unstable') {\n"
                        + "      steps {\n"
                        + "        catchError(buildResult: 'UNSTABLE', stageResult: 'UNSTABLE', message: 'Non-fatal lint') {\n"
                        + "          error('lint failed')\n"
                        + "        }\n"
                        + "      }\n"
                        + "    }\n"
                        + "    stage('Quality Gate') {\n"
                        + "      steps {\n"
                        + "        catchError(buildResult: 'UNSTABLE', stageResult: 'UNSTABLE') {\n"
                        + "          error('quality gate warning')\n"
                        + "        }\n"
                        + "      }\n"
                        + "    }\n"
                        + "    stage('TryCatch Unstable') {\n"
                        + "      steps {\n"
                        + "        script {\n"
                        + "          try {\n"
                        + "            error('transient check')\n"
                        + "          } catch (Exception e) {\n"
                        + "            unstable('warned after catch')\n"
                        + "          }\n"
                        + "        }\n"
                        + "      }\n"
                        + "    }\n"
                        + "    stage('TryCatch Swallowed') {\n"
                        + "      steps {\n"
                        + "        script {\n"
                        + "          try {\n"
                        + "            error('ignored')\n"
                        + "          } catch (Exception e) {\n"
                        + "            echo 'recovered'\n"
                        + "          }\n"
                        + "        }\n"
                        + "      }\n"
                        + "    }\n"
                        + "    stage('CatchError Failed') {\n"
                        + "      steps {\n"
                        + "        catchError(buildResult: 'FAILURE', stageResult: 'FAILURE', message: 'Fatal caught') {\n"
                        + "          error('fatal')\n"
                        + "        }\n"
                        + "      }\n"
                        + "    }\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0));
        Map<String, StageNodeDto> byName = toMap(StageTreeExtractor.extractStages(run));

        assertEquals("UNSTABLE", byName.get("CatchError Unstable").getStatus());
        assertEquals("Non-fatal lint", byName.get("CatchError Unstable").getErrorSummary());
        assertEquals("UNSTABLE", byName.get("Quality Gate").getStatus());
        assertEquals("quality gate warning", byName.get("Quality Gate").getErrorSummary());
        assertEquals("UNSTABLE", byName.get("TryCatch Unstable").getStatus());
        assertEquals("warned after catch", byName.get("TryCatch Unstable").getErrorSummary());
        assertEquals("SUCCESS", byName.get("TryCatch Swallowed").getStatus());
        assertNull(byName.get("TryCatch Swallowed").getErrorSummary());
        assertEquals("FAILED", byName.get("CatchError Failed").getStatus());
        assertEquals("Fatal caught", byName.get("CatchError Failed").getErrorSummary());
    }

    private static Map<String, StageNodeDto> toMap(List<StageNodeDto> stages) {
        return stages.stream().collect(Collectors.toMap(StageNodeDto::getName, s -> s));
    }
}
