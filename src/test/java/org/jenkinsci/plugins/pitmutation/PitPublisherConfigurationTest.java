package org.jenkinsci.plugins.pitmutation;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.jenkinsci.plugins.pitmutation.targets.MutationStats;
import org.jenkinsci.plugins.pitmutation.targets.ProjectMutations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import hudson.model.Result;
import hudson.model.TaskListener;

/**
 * The build conditions have to follow the configured settings (JENKINS-68294, issue #397). Jenkins creates the
 * publisher with the no-argument constructor and then calls the setters, which is the path the other publisher tests
 * skip by using the protected constructor.
 */
public class PitPublisherConfigurationTest {

    @Mock
    private PitBuildAction action;
    @Mock
    private ProjectMutations report;
    @Mock
    private MutationStats stats;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        when(action.getReport()).thenReturn(report);
        when(report.getMutationStats()).thenReturn(stats);
    }

    /**
     * Same construction as Jenkins: the no-argument constructor, then the setters.
     */
    private PitPublisher publisherWithMinimumKillRatio(float minimumKillRatio) throws Exception {
        PitPublisher publisher = withListener(new PitPublisher());
        publisher.setMinimumKillRatio(minimumKillRatio);
        return publisher;
    }

    /**
     * The conditions log to the listener, which is only set once a build runs.
     */
    private static PitPublisher withListener(PitPublisher publisher) throws Exception {
        Field listener = PitPublisher.class.getDeclaredField("listener");
        listener.setAccessible(true);
        listener.set(publisher, TaskListener.NULL);
        return publisher;
    }

    private void currentKillPercentIs(float percent) {
        when(stats.getKillPercent()).thenReturn(percent);
    }

    private void previousBuildHadKillPercent(float percent) {
        PitBuildAction previousAction = mock(PitBuildAction.class);
        ProjectMutations previousReport = mock(ProjectMutations.class);
        MutationStats previousStats = mock(MutationStats.class);
        when(action.getPreviousAction()).thenReturn(previousAction);
        when(previousAction.getReport()).thenReturn(previousReport);
        when(previousReport.getMutationStats()).thenReturn(previousStats);
        when(previousStats.getKillPercent()).thenReturn(percent);
    }

    @Test
    public void minimumKillRatioSetAfterConstructionFailsTheBuildWhenNotMet() throws Exception {
        PitPublisher publisher = publisherWithMinimumKillRatio(80f);

        currentKillPercentIs(50f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.FAILURE));
        currentKillPercentIs(79.9f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.FAILURE));
    }

    @Test
    public void minimumKillRatioSetAfterConstructionPassesTheBuildWhenMet() throws Exception {
        PitPublisher publisher = publisherWithMinimumKillRatio(80f);

        currentKillPercentIs(80f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
        currentKillPercentIs(95f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
    }

    @Test
    public void withoutAnySettingsTheBuildIsNotFailedForAThreshold() throws Exception {
        PitPublisher publisher = withListener(new PitPublisher());

        currentKillPercentIs(10f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
    }

    @Test
    public void changingTheMinimumKillRatioAgainUsesTheLatestValue() throws Exception {
        PitPublisher publisher = publisherWithMinimumKillRatio(80f);
        currentKillPercentIs(50f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.FAILURE));

        publisher.setMinimumKillRatio(20f);

        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
    }

    @Test
    public void killRatioMustImproveSetAfterConstructionMakesTheBuildUnstableWhenItDrops() throws Exception {
        PitPublisher publisher = withListener(new PitPublisher());
        publisher.setKillRatioMustImprove(true);
        previousBuildHadKillPercent(60f);

        currentKillPercentIs(55f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.UNSTABLE));
        currentKillPercentIs(60f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
        currentKillPercentIs(70f);
        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
    }

    @Test
    public void turningKillRatioMustImproveOffAgainIsHonoured() throws Exception {
        PitPublisher publisher = withListener(new PitPublisher());
        publisher.setKillRatioMustImprove(true);
        publisher.setKillRatioMustImprove(false);
        previousBuildHadKillPercent(60f);
        currentKillPercentIs(10f);

        assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
    }

    @Test
    public void theOrderOfTheSettersDoesNotMatter() throws Exception {
        PitPublisher ratioFirst = withListener(new PitPublisher());
        ratioFirst.setMinimumKillRatio(80f);
        ratioFirst.setKillRatioMustImprove(true);

        PitPublisher improveFirst = withListener(new PitPublisher());
        improveFirst.setKillRatioMustImprove(true);
        improveFirst.setMinimumKillRatio(80f);

        previousBuildHadKillPercent(90f);
        for (PitPublisher publisher : new PitPublisher[]{ratioFirst, improveFirst}) {
            currentKillPercentIs(50f);
            // Below the minimum: failure outranks the unstable result of a drop.
            assertThat(publisher.decideBuildResult(action), equalTo(Result.FAILURE));
            currentKillPercentIs(85f);
            // Above the minimum but worse than the previous build.
            assertThat(publisher.decideBuildResult(action), equalTo(Result.UNSTABLE));
            currentKillPercentIs(95f);
            assertThat(publisher.decideBuildResult(action), equalTo(Result.SUCCESS));
        }
    }

    @Test
    public void jobsSavedWithStaleConditionsPickUpTheirSettingsWhenLoaded() throws Exception {
        // A job saved by an affected version holds the configured values, next to conditions that were built from
        // the constructor's defaults. Reproduce that state, then do what loading the job does.
        PitPublisher publisher = withListener(new PitPublisher());
        Field minimumKillRatio = PitPublisher.class.getDeclaredField("minimumKillRatio");
        minimumKillRatio.setAccessible(true);
        minimumKillRatio.setFloat(publisher, 80f);
        currentKillPercentIs(50f);
        assertThat("precondition: conditions are stale", publisher.decideBuildResult(action), equalTo(Result.SUCCESS));

        assertThat(publisher.readResolve(), equalTo(publisher));

        assertThat(publisher.decideBuildResult(action), equalTo(Result.FAILURE));
    }
}
