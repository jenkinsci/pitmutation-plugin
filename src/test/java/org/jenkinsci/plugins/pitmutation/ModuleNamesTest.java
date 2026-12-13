package org.jenkinsci.plugins.pitmutation;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;

/**
 * Module labelling for multi-module builds (JENKINS-70363, issue #399): modules were shown as numbers, with the first
 * one labelled "null".
 */
public class ModuleNamesTest {

    private static final String WORKSPACE = "/var/jenkins/workspace/job";

    @Test
    public void usesModuleDirectoryBelowTheWorkspace() {
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-model/target/pit-reports/mutations.xml", WORKSPACE, 0), equalTo("my-model"));
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-service-builder/target/pit-reports/mutations.xml", WORKSPACE, 1), equalTo("my-service-builder"));
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-service/target/pit-reports/20221230/mutations.xml", WORKSPACE, 2), equalTo("my-service"));
    }

    @Test
    public void toleratesTrailingSeparatorOnBase() {
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-model/target/pit-reports/mutations.xml", WORKSPACE + "/", 0), equalTo("my-model"));
    }

    @Test
    public void handlesWindowsSeparators() {
        final String base = "C:\\jenkins\\workspace\\job";
        assertThat(ModuleNames.deriveModuleName(
            base + "\\my-model\\target\\pit-reports\\mutations.xml", base, 0), equalTo("my-model"));
        // Base given with forward slashes, report with backslashes, as can happen across controller and agent.
        assertThat(ModuleNames.deriveModuleName(
            base + "\\my-model\\target\\pit-reports\\mutations.xml", "C:/jenkins/workspace/job", 0), equalTo("my-model"));
    }

    @Test
    public void baseIsMatchedByWholeDirectoryNotByTextPrefix() {
        // "/var/jenkins/workspace/job" is a text prefix of ".../job2/..." but not a parent directory of it.
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "2/other-module/target/pit-reports/mutations.xml", WORKSPACE, 0), equalTo("other-module"));
    }

    @Test
    public void baseOccurringElsewhereInThePathIsNotStripped() {
        // The old implementation removed every occurrence of the base text, not just the leading one.
        assertThat(ModuleNames.deriveModuleName("/ws/a/ws/b/target/pit-reports/mutations.xml", "/ws", 0), equalTo("a"));
    }

    @Test
    public void fallsBackToTheModuleDirectoryWhenThereIsNoBase() {
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-model/target/pit-reports/mutations.xml", null, 0), equalTo("my-model"));
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-model/target/pit-reports/mutations.xml", "", 0), equalTo("my-model"));
        assertThat(ModuleNames.deriveModuleName(
            WORKSPACE + "/my-model/target/pit-reports/mutations.xml", "   ", 0), equalTo("my-model"));
    }

    @Test
    public void fallsBackToTheModuleDirectoryWhenReportIsNotBelowBase() {
        assertThat(ModuleNames.deriveModuleName(
            "/somewhere/else/my-model/target/pit-reports/mutations.xml", WORKSPACE, 0), equalTo("my-model"));
    }

    @Test
    public void recognisesGradleBuildFolder() {
        assertThat(ModuleNames.deriveModuleName(
            "/elsewhere/api/build/reports/pitest/mutations.xml", null, 0), equalTo("api"));
    }

    @Test
    public void neverProducesTheTextNull() {
        for (int i = 0; i < 3; i++) {
            final String name = ModuleNames.deriveModuleName("/mutations.xml", null, i);
            assertThat(name, not(equalTo("null")));
            assertThat(name, equalTo(String.valueOf(i)));
        }
        // Report sitting directly in the base directory.
        assertThat(ModuleNames.deriveModuleName(WORKSPACE + "/mutations.xml", WORKSPACE, 0), equalTo("0"));
        assertThat(ModuleNames.deriveModuleName(null, null, 0), equalTo("0"));
    }

    @Test
    public void reportDirectlyInBaseIsNotNamedAfterTheFile() {
        assertThat(ModuleNames.deriveModuleName(WORKSPACE + "/mutations.xml", WORKSPACE, 0), not(equalTo("mutations.xml")));
    }

    @Test
    public void modulesThatResolveToTheSameNameAreKeptApart() {
        // Nested modules share their first directory below the workspace.
        final Set<String> used = new HashSet<>();
        final String first = ModuleNames.makeUnique("parent", used, 0);
        final String second = ModuleNames.makeUnique("parent", used, 1);
        final String third = ModuleNames.makeUnique("parent", used, 2);

        assertThat(first, equalTo("parent"));
        assertThat(second, equalTo("parent-1"));
        assertThat(third, equalTo("parent-2"));
        assertThat(used, hasSize(3));
    }

    @Test
    public void uniqueNamesAreLeftAlone() {
        final Set<String> used = new HashSet<>();
        assertThat(ModuleNames.makeUnique("a", used, 0), equalTo("a"));
        assertThat(ModuleNames.makeUnique("b", used, 1), equalTo("b"));
    }
}
