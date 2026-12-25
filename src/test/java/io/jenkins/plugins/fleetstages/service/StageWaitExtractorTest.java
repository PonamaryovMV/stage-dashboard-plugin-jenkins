package io.jenkins.plugins.fleetstages.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import hudson.model.Result;
import io.jenkins.plugins.fleetstages.model.RunGraphDto;
import io.jenkins.plugins.fleetstages.model.StageNodeDto;
import io.jenkins.plugins.fleetstages.service.StageNodeSupport.StageBuilder;
import io.jenkins.plugins.fleetstages.service.StageWaitExtractor.RunWaitInfo;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.actions.ArgumentsAction;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.support.actions.PauseAction;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

/**
 * Unit tests for {@link StageWaitExtractor} and wait fields on {@link StageNodeDto}.
 */
public class StageWaitExtractorTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    @Test
    public void classifiesPauseCausesStrictly() {
        assertEquals("agent", StageWaitExtractor.classifyCause("Queue"));
        assertEquals("agent", StageWaitExtractor.classifyCause("Waiting for next available executor"));
        assertEquals("agent", StageWaitExtractor.classifyCause("Agent offline"));
        assertEquals("lock", StageWaitExtractor.classifyCause("Lock"));
        assertEquals("lock", StageWaitExtractor.classifyCause("Waiting for lockable resource"));
        assertNull(StageWaitExtractor.classifyCause("Input"));
        assertNull(StageWaitExtractor.classifyCause("Pause"));
        assertNull(StageWaitExtractor.classifyCause(" "));
        assertNull(StageWaitExtractor.classifyCause(null));
    }

    @Test
    public void attributesCompletedAgentAndLockWaitsToInnermostStageOnly() {
        TestBlockStartNode parentHub = new TestBlockStartNode("1", Collections.emptyList());
        TestBlockStartNode branchStage = new TestBlockStartNode("2", List.of(parentHub));
        TestFlowNode agentStep = new TestFlowNode("3", List.of(branchStage, parentHub));
        agentStep.addAction(new FixedPauseAction("Queue", 1_000L, 61_000L, false));
        agentStep.addAction(new FixedArgumentsAction(Map.of("label", "k8s-prod")));

        TestBlockStartNode lockStage = new TestBlockStartNode("4", Collections.emptyList());
        TestFlowNode lockStep = new TestFlowNode("5", List.of(lockStage));
        lockStep.addAction(new FixedPauseAction("Lock", 10_000L, 190_000L, false));
        lockStep.addAction(new FixedArgumentsAction(Map.of("resource", "prod-stand")));

        TestFlowNode inputStep = new TestFlowNode("6", List.of(lockStage));
        inputStep.addAction(new FixedPauseAction("Input", 200_000L, 250_000L, false));

        StageBuilder parentBuilder = new StageBuilder(parentHub, "Parallel", false);
        StageBuilder branchBuilder = new StageBuilder(branchStage, "Build", true);
        StageBuilder lockBuilder = new StageBuilder(lockStage, "Deploy", false);

        Map<String, StageBuilder> builders = new LinkedHashMap<>();
        builders.put("1", parentBuilder);
        builders.put("2", branchBuilder);
        builders.put("4", lockBuilder);

        StageWaitExtractor.applyStageWaits(
                List.of(parentHub, branchStage, agentStep, lockStage, lockStep, inputStep),
                builders,
                300_000L);

        assertEquals(0L, parentBuilder.pauseMillis);
        assertNull(parentBuilder.waitReason);

        assertEquals(60_000L, branchBuilder.pauseMillis);
        assertEquals("agent", branchBuilder.waitReason);
        assertEquals("k8s-prod", branchBuilder.waitTarget);
        assertFalse(branchBuilder.waiting);

        assertEquals(180_000L, lockBuilder.pauseMillis);
        assertEquals("lock", lockBuilder.waitReason);
        assertEquals("prod-stand", lockBuilder.waitTarget);
        assertFalse(lockBuilder.waiting);
    }

    @Test
    public void tracksActivePausedWaitAndSerializesDtoJson() {
        TestBlockStartNode stageNode = new TestBlockStartNode("10", Collections.emptyList());
        TestFlowNode waitNode = new TestFlowNode("11", List.of(stageNode));
        waitNode.addAction(new FixedPauseAction("Queue", 100_000L, 0L, true));
        waitNode.addAction(new FixedArgumentsAction(Map.of("label", "docker-heavy")));

        StageBuilder sb = new StageBuilder(stageNode, "Build", false);
        Map<String, StageBuilder> builders = Map.of("10", sb);

        StageWaitExtractor.applyStageWaits(List.of(stageNode, waitNode), builders, 145_000L);

        assertEquals(45_000L, sb.pauseMillis);
        assertEquals("agent", sb.waitReason);
        assertEquals("docker-heavy", sb.waitTarget);
        assertTrue(sb.waiting);

        StageNodeDto dto = StageNodeSupport.buildStageDto(sb, Collections.emptyMap(), true, Result.SUCCESS, 145_000L);
        assertEquals(45_000L, dto.getPauseMillis());
        assertEquals("agent", dto.getWaitReason());
        assertEquals("docker-heavy", dto.getWaitTarget());
        assertTrue(dto.isWaiting());

        JSONObject json = dto.toJson();
        assertEquals(45_000L, json.getLong("pauseMillis"));
        assertEquals(100_000L, json.getLong("waitSinceMillis"));
        assertEquals("agent", json.getString("waitReason"));
        assertEquals("docker-heavy", json.getString("waitTarget"));
        assertTrue(json.getBoolean("waiting"));
    }

    @Test
    public void extractsPreStageRunWaitAndParsesQueueLabel() {
        TestFlowNode nodeStep = new TestFlowNode("1", Collections.emptyList());
        nodeStep.addAction(new FixedPauseAction("Queue", 50_000L, 0L, true));
        nodeStep.addAction(new FixedArgumentsAction(Map.of("label", "linux")));

        RunWaitInfo info = StageWaitExtractor.applyStageWaits(
                null, List.of(nodeStep), Collections.emptyMap(), Collections.emptyMap(), 120_000L);
        assertEquals(70_000L, info.pauseMillis);
        assertEquals(50_000L, info.waitSinceMillis);
        assertEquals("agent", info.waitReason);
        assertEquals("linux", info.waitTarget);
        assertTrue(info.waiting);
        assertNull(StageWaitExtractor.extractLabelFromWhy("Still waiting to schedule task"));
        assertEquals("linux", StageWaitExtractor.extractLabelFromWhy("Waiting for next available executor on ‘linux’"));
        assertEquals("k8s-prod", StageWaitExtractor.extractLabelFromWhy("Waiting for next available executor on 'k8s-prod'"));
        assertEquals("k8s", StageWaitExtractor.extractLabelFromWhy("There are no nodes with the label ‘k8s’"));

        RunGraphDto runDto = new RunGraphDto(
                "fp/app#1", "fp", "app", "fp/app", "/job/fp/job/app/",
                1, "/job/fp/job/app/1/", "RUNNING", true, 40_000L, 80_000L, null, 0, Collections.emptyList());
        runDto.setWaiting(true);
        runDto.setWaitReason("agent");
        runDto.setWaitTarget("linux");
        runDto.setWaitMessage("Waiting for next available executor on ‘linux’");
        runDto.setWaitPauseMillis(70_000L);
        runDto.setWaitSinceMillis(50_000L);

        JSONObject json = runDto.toJson();
        assertTrue(json.getBoolean("waiting"));
        assertEquals("agent", json.getString("waitReason"));
        assertEquals("linux", json.getString("waitTarget"));
        assertEquals("Waiting for next available executor on ‘linux’", json.getString("waitMessage"));
        assertEquals(70_000L, json.getLong("waitPauseMillis"));
        assertEquals(50_000L, json.getLong("waitSinceMillis"));
    }

    private static class TestFlowNode extends FlowNode {
        private final List<BlockStartNode> enclosing;

        TestFlowNode(String id, List<BlockStartNode> enclosing) {
            super(null, id);
            this.enclosing = enclosing;
        }

        @Override
        protected String getTypeDisplayName() {
            return "TestStep";
        }

        @Override
        public List<BlockStartNode> getEnclosingBlocks() {
            return enclosing;
        }

        @Override
        public List<BlockStartNode> iterateEnclosingBlocks() {
            return enclosing;
        }

        @Override
        public void save() throws IOException {
        }
    }

    private static final class TestBlockStartNode extends BlockStartNode {
        private final List<BlockStartNode> enclosing;

        TestBlockStartNode(String id, List<BlockStartNode> enclosing) {
            super(null, id);
            this.enclosing = enclosing;
        }

        @Override
        protected String getTypeDisplayName() {
            return "TestStage";
        }

        @Override
        public List<BlockStartNode> getEnclosingBlocks() {
            return enclosing;
        }

        @Override
        public List<BlockStartNode> iterateEnclosingBlocks() {
            return enclosing;
        }

        @Override
        public void save() throws IOException {
        }
    }

    private static final class FixedPauseAction extends PauseAction {
        private final long start;
        private final long end;
        private final boolean paused;

        FixedPauseAction(String cause, long start, long end, boolean paused) {
            super(cause);
            this.start = start;
            this.end = end;
            this.paused = paused;
        }

        @Override
        public long getStartTime() {
            return start;
        }

        @Override
        public long getEndTime() {
            return end;
        }

        @Override
        public boolean isPaused() {
            return paused;
        }

        @Override
        public long getPauseDuration() {
            return paused ? 0L : Math.max(0L, end - start);
        }
    }

    private static final class FixedArgumentsAction extends ArgumentsAction {
        private final Map<String, Object> args;

        FixedArgumentsAction(Map<String, Object> args) {
            this.args = args;
        }

        @Override
        protected Map<String, Object> getArgumentsInternal() {
            return args;
        }
    }
}
