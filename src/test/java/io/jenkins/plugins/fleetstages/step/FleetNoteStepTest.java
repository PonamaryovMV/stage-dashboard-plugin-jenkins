package io.jenkins.plugins.fleetstages.step;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import io.jenkins.plugins.fleetstages.service.StageTreeExtractor;
import java.util.List;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

public class FleetNoteStepTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    @Test
    public void attachesAndUpdatesStageNotesInMemoryAndJson() throws Exception {
        j.timeout = 240;
        WorkflowJob job = j.createProject(WorkflowJob.class, "note-demo");
        job.setDefinition(new CpsFlowDefinition(
                "node {\n"
                + "  stage('Checkout') {\n"
                + "    fleetNote 'v1.8.4'\n"
                + "  }\n"
                + "  stage('Build: api') {\n"
                + "    fleetNote title: 'Образ', text: 'Проверка...', tone: 'info'\n"
                + "    fleetNote title: 'Устаревший образ', text: 'Обновиться на base-jdk:17.0.12', tone: 'warn'\n"
                + "  }\n"
                + "  stage('UnitTest') {\n"
                + "    echo 'ok'\n"
                + "  }\n"
                + "}\n",
                true));

        WorkflowRun run = j.buildAndAssertSuccess(job);
        List<StageNodeDto> stages = StageTreeExtractor.extractStages(run);
        assertEquals(3, stages.size());

        StageNodeDto checkout = stages.get(0);
        assertNotNull(checkout.getNote());
        assertNull(checkout.getNote().getTitle());
        assertEquals("v1.8.4", checkout.getNote().getText());
        assertEquals("info", checkout.getNote().getTone());

        StageNodeDto build = stages.get(1);
        assertNotNull(build.getNote());
        assertEquals("Устаревший образ", build.getNote().getTitle());
        assertEquals("Обновиться на base-jdk:17.0.12", build.getNote().getText());
        assertEquals("warn", build.getNote().getTone());

        JSONObject buildJson = build.toJson();
        JSONObject noteJson = buildJson.getJSONObject("note");
        assertEquals("Устаревший образ", noteJson.getString("title"));
        assertEquals("Обновиться на base-jdk:17.0.12", noteJson.getString("text"));
        assertEquals("warn", noteJson.getString("tone"));

        StageNodeDto unitTest = stages.get(2);
        assertNull(unitTest.getNote());
    }

    @Test
    public void repeatedFleetNoteReplacesActionInsteadOfAppending() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, "note-replace-job");
        job.setDefinition(new CpsFlowDefinition(
                "node {\n"
                        + "  stage('Deploy') {\n"
                        + "    fleetNote text: 'Step 1', title: 'Progress', tone: 'info'\n"
                        + "    fleetNote text: 'Step 2', title: 'Progress', tone: 'ok'\n"
                        + "  }\n"
                        + "}\n",
                true));

        WorkflowRun run = j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        var deployNode = new org.jenkinsci.plugins.workflow.graphanalysis.DepthFirstScanner()
                .allNodes(run.getExecution().getCurrentHeads()).stream()
                .filter(n -> n.getActions(io.jenkins.plugins.fleetstages.model.FleetStageNoteAction.class).size() > 0)
                .findFirst()
                .orElseThrow();
        assertEquals(1, deployNode.getActions(io.jenkins.plugins.fleetstages.model.FleetStageNoteAction.class).size());
        assertEquals("Step 2", deployNode.getAction(io.jenkins.plugins.fleetstages.model.FleetStageNoteAction.class).getText());
    }

    @Test
    public void attachesStageDescriptionViaStepAndWithEnvAndRecordsStartTime() throws Exception {
        j.timeout = 240;
        WorkflowJob job = j.createProject(WorkflowJob.class, "desc-demo");
        job.setDefinition(new CpsFlowDefinition(
                "node {\n"
                + "  stage('DWH Sync') {\n"
                + "    fleet_stage_description 'Синхронизирует витрины данных с DWH'\n"
                + "    echo 'synced'\n"
                + "  }\n"
                + "  stage('Canary Gate') {\n"
                + "    withEnv(['fleet_stage_description=Проверяет метрики канареечного релиза']) {\n"
                + "      echo 'canary ok'\n"
                + "    }\n"
                + "  }\n"
                + "  stage('Plain') {\n"
                + "    echo 'plain'\n"
                + "  }\n"
                + "}\n",
                true));

        WorkflowRun run = j.buildAndAssertSuccess(job);
        List<StageNodeDto> stages = StageTreeExtractor.extractStages(run);
        assertEquals(3, stages.size());
        assertEquals("Синхронизирует витрины данных с DWH", stages.get(0).getDescription());
        assertEquals("Проверяет метрики канареечного релиза", stages.get(1).getDescription());
        assertNull(stages.get(2).getDescription());
        org.junit.Assert.assertTrue("startTimeMillis must be populated (#A46)", stages.get(0).getStartTimeMillis() > 0L);
    }
}
