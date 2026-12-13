package org.jenkinsci.plugins.pitmutation.targets;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;

import org.jenkinsci.plugins.pitmutation.PitBuildAction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The first build of a job has no earlier build to compare with. Opening its report used to fail with a
 * NullPointerException in {@code getPreviousResult} (JENKINS-50588, issue #391); this keeps that fixed.
 */
public class FirstBuildResultTest {

    private PitBuildAction firstBuild;

    @BeforeEach
    public void setUp() {
        firstBuild = mock(PitBuildAction.class);
        when(firstBuild.getReports()).thenReturn(new HashMap<>());
        when(firstBuild.getPreviousAction()).thenReturn(null);
    }

    @Test
    public void projectResultHasNoPreviousResult() {
        assertThat(new ProjectMutations(firstBuild).getPreviousResult(), is(nullValue()));
    }

    @Test
    public void singleModuleResultHasNoPreviousResult() {
        assertThat(new SingleModuleResult(firstBuild).getPreviousResult(), is(nullValue()));
    }

    @Test
    public void projectResultCanBeHashedAndComparedWithoutAPreviousBuild() {
        // Stapler calls toString() and so hashCode() on the object while dispatching the request, which is where
        // the original exception came from.
        ProjectMutations result = new ProjectMutations(firstBuild);

        result.hashCode();
        assertThat(result.equals(new ProjectMutations(firstBuild)), is(true));
    }

    @Test
    public void singleModuleResultCanBeHashedWithoutAPreviousBuild() {
        new SingleModuleResult(firstBuild).hashCode();
    }
}
