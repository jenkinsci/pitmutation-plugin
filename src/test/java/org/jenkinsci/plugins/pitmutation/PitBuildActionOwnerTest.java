package org.jenkinsci.plugins.pitmutation;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import org.junit.jupiter.api.Test;

import hudson.model.Run;

/**
 * The action must not save a reference to its build in {@code build.xml} (JENKINS-50063, issue #389), so the build is
 * given back to it by Jenkins instead.
 */
public class PitBuildActionOwnerTest {

    @Test
    public void ownerIsNotSavedWithTheBuild() throws Exception {
        Field owner = PitBuildAction.class.getDeclaredField("owner");

        assertThat(Modifier.isTransient(owner.getModifiers()), is(true));
    }

    @Test
    public void ownerIsKnownAfterTheActionIsCreated() {
        Run<?, ?> run = mock(Run.class);

        assertThat(new PitBuildAction(run).getOwner(), sameInstance(run));
    }

    @Test
    public void ownerIsRestoredWhenTheBuildIsLoaded() {
        // After loading, Jenkins creates the action without calling the constructor, so the owner starts out empty.
        PitBuildAction loaded = new PitBuildAction(null);
        assertThat(loaded.getOwner(), nullValue());
        Run<?, ?> run = mock(Run.class);

        loaded.onLoad(run);

        assertThat(loaded.getOwner(), sameInstance(run));
    }

    @Test
    public void ownerIsSetWhenTheActionIsAttached() {
        PitBuildAction action = new PitBuildAction(null);
        Run<?, ?> run = mock(Run.class);

        action.onAttached(run);

        assertThat(action.getOwner(), sameInstance(run));
    }
}
