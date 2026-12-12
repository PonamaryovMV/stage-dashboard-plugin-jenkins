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
}
