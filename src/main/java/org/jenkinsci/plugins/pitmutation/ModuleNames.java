package org.jenkinsci.plugins.pitmutation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Works out the name of the module a PIT report belongs to, so that each module's report is published under its own
 * {@code mutation-report-<name>} folder and shown with a meaningful label.
 * <p>
 * Everything here operates on plain strings (no Jenkins types), so that it behaves the same for controller and agent
 * paths, for Unix and Windows separators, and can be unit tested in isolation.
 */
final class ModuleNames {

    /**
     * Build output folders that sit directly inside a module directory (Maven and Gradle respectively).
     */
    private static final String[] BUILD_OUTPUT_FOLDERS = {"target", "build"};

    private ModuleNames() {
    }

    /**
     * Derive the module name for a report.
     * <ol>
     * <li>If the report lives below {@code base}, the module is the first directory below {@code base}.</li>
     * <li>Otherwise (or if {@code base} is unknown) the module is the directory that contains the build output
     * folder ({@code target} or {@code build}) the report is in.</li>
     * <li>As a last resort, the report's position in the list is used. It is never the literal text "null".</li>
     * </ol>
     *
     * @param reportRemote the full path of the report file
     * @param base         the directory the reports were searched from, may be blank
     * @param index        the report's position in the list of reports found
     * @return a non-empty module name that contains no path separators
     */
    static String deriveModuleName(String reportRemote, String base, int index) {
        final List<String> report = segments(reportRemote);

        final List<String> baseSegments = segments(base);
        if (!baseSegments.isEmpty() && startsWith(report, baseSegments)) {
            final List<String> relative = report.subList(baseSegments.size(), report.size());
            // Needs at least a directory plus the report file itself. A report sitting directly in the base
            // directory tells us nothing about which module it came from.
            if (relative.size() >= 2) {
                return relative.get(0);
            }
        }

        // Directories only: drop the file name.
        final List<String> directories = report.size() > 1 ? report.subList(0, report.size() - 1) : new ArrayList<String>();
        for (int i = directories.size() - 1; i > 0; i--) {
            if (isBuildOutputFolder(directories.get(i))) {
                return directories.get(i - 1);
            }
        }

        return String.valueOf(index);
    }

    /**
     * Make a module name unique among the names already used in this build. Without this, two modules that resolve
     * to the same name would silently overwrite each other's report.
     *
     * @param name  the proposed name
     * @param used  the names already taken; the returned name is added to it
     * @param index the report's position, used to build the suffix
     * @return the proposed name if free, otherwise the name with a suffix that makes it unique
     */
    static String makeUnique(String name, Set<String> used, int index) {
        String candidate = name;
        int suffix = index;
        while (!used.add(candidate)) {
            candidate = name + "-" + suffix++;
        }
        return candidate;
    }

    private static boolean isBuildOutputFolder(String segment) {
        for (String folder : BUILD_OUTPUT_FOLDERS) {
            if (folder.equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWith(List<String> path, List<String> prefix) {
        if (prefix.size() > path.size()) {
            return false;
        }
        for (int i = 0; i < prefix.size(); i++) {
            if (!prefix.get(i).equals(path.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Split a path on either kind of separator, ignoring empty segments (leading, trailing or doubled separators).
     */
    private static List<String> segments(String path) {
        final List<String> result = new ArrayList<String>();
        if (path == null) {
            return result;
        }
        for (String part : path.split("[/\\\\]")) {
            if (!part.isEmpty()) {
                result.add(part);
            }
        }
        return result;
    }
}
