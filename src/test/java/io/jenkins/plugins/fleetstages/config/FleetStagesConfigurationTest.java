package io.jenkins.plugins.fleetstages.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

/**
 * Unit/integration tests for {@link FleetStagesConfiguration} persistence and bounds.
 */
public class FleetStagesConfigurationTest {

    @Rule
    public JenkinsRule j = new JenkinsRule();

    @Test
    public void parallelCollapseThresholdDefaultsAndClamps() {
        FleetStagesConfiguration cfg = FleetStagesConfiguration.get();
        assertNotNull(cfg);
        assertEquals(6, cfg.getParallelCollapseThreshold());

        cfg.setParallelCollapseThreshold(0);
        assertEquals(0, cfg.getParallelCollapseThreshold());

        cfg.setParallelCollapseThreshold(-5);
        assertEquals(0, cfg.getParallelCollapseThreshold());

        cfg.setParallelCollapseThreshold(250);
        assertEquals(100, cfg.getParallelCollapseThreshold());

        cfg.setParallelCollapseThreshold(12);
        assertEquals(12, cfg.getParallelCollapseThreshold());
    }
}
