package org.jenkinsci.plugins.pitmutation;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.core.Is.is;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

/**
 * Reports written by PIT 1.9.0 and later contain elements the plugin does not use, such as {@code <indexes>} and
 * {@code <blocks>}. Reading them used to fail with "Bean has no property named indexes" (JENKINS-68990, issue #398).
 */
public class MutationReportNewerPitFormatTest {

    private InputStream mutationsXml;

    @BeforeEach
    public void setUp() {
        mutationsXml = getClass().getResourceAsStream("testmutations-03.xml");
        assertThat("test resource is missing", mutationsXml, is(notNullValue()));
    }

    @Test
    public void parsesReportContainingIndexesAndBlocks() throws IOException, SAXException {
        MutationReport report = MutationReport.create(mutationsXml);

        assertThat(report.getMutationStats().getTotalMutations(), is(4));
        assertThat(report.getMutationStats().getKillCount(), is(2));
        assertThat(report.getMutationStats().getUndetected(), is(2));
    }

    @Test
    public void stillReadsTheElementsThePluginUses() throws IOException, SAXException {
        MutationReport report = MutationReport.create(mutationsXml);

        List<Mutation> calculator = new ArrayList<>(report.getMutationsForClassName("com.application.math.Calculator"));
        assertThat(calculator, hasSize(2));

        Mutation killed = calculator.get(0);
        assertThat(killed.isDetected(), is(true));
        assertThat(killed.getStatus(), is("KILLED"));
        assertThat(killed.getSourceFile(), is("Calculator.java"));
        assertThat(killed.getMutatedMethod(), is("add"));
        assertThat(killed.getLineNumber(), is(12));
        assertThat(killed.getMutatorClass(), is("Math"));
        assertThat(killed.getKillingTest(),
            is("com.application.math.CalculatorTest.addsNumbers(com.application.math.CalculatorTest)"));
        assertThat(killed.getDescription(), is("Replaced integer addition with subtraction"));

        Mutation survived = calculator.get(1);
        assertThat(survived.isDetected(), is(false));
        assertThat(survived.getStatus(), is("SURVIVED"));
        assertThat(survived.getLineNumber(), is(20));
    }

    @Test
    public void groupsMutationsByPackage() throws IOException, SAXException {
        MutationReport report = MutationReport.create(mutationsXml);

        assertThat(report.getMutationsByPackage().keySet().stream().sorted().collect(java.util.stream.Collectors.toList()),
            contains("com.application.math", "com.application.text"));
        assertThat(report.getMutationsForPackage("com.application.math"), hasSize(2));
        assertThat(report.getMutationsForPackage("com.application.text"), hasSize(2));
    }

    @Test
    public void ignoresElementsAddedByFuturePitReleases() throws IOException, SAXException {
        // The last mutation in the fixture carries an element no version of the plugin knows about.
        MutationReport report = MutationReport.create(mutationsXml);

        List<Mutation> text = new ArrayList<>(report.getMutationsForClassName("com.application.text.Formatter"));
        assertThat(text, hasSize(2));
        assertThat(text.get(1).getStatus(), is("TIMED_OUT"));
        assertThat(text.get(1).getDescription(), is("negated conditional"));
    }
}
