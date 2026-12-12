package org.jenkinsci.plugins.pitmutation;


import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
/**
 * The parsed reports are read back from the build's {@code mutation-report-*} folders on demand, so they must not also
 * be written into the build's {@code build.xml}.
 */
public class PitBuildActionPersistenceTest {

    @Test
    public void parsedReportsAreNotSavedWithTheBuild() throws Exception {
        Field reports = PitBuildAction.class.getDeclaredField("reports");

        assertThat("reports can be re-read from disk, saving them would copy every mutation into build.xml",
            Modifier.isTransient(reports.getModifiers()), is(true));
    }
}
