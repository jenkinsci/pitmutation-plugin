package org.jenkinsci.plugins.pitmutation;

import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.Util;
import hudson.model.*;
import hudson.remoting.VirtualChannel;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.BuildStepMonitor;
import hudson.tasks.Publisher;
import hudson.tasks.Recorder;
import jenkins.tasks.SimpleBuildStep;
import net.sf.json.JSONObject;
import org.jenkinsci.Symbol;
import org.jenkinsci.plugins.pitmutation.targets.MutationStats;
import org.jenkinsci.remoting.RoleChecker;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.StaplerRequest;

import javax.annotation.Nonnull;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The type Pit publisher.
 *
 * @author edward
 */
public class PitPublisher extends Recorder implements SimpleBuildStep {

    public static final String SINGLE_MODULE_REPORT_FOLDER = "mutation-report-all";
    public static final String MULTI_MODULE_REPORT_FORMAT = "mutation-report-%s";

    private List<Condition> buildConditions;
    private String mutationStatsFile;
    private boolean killRatioMustImprove;
    private float minimumKillRatio;
    private transient TaskListener listener;
    private Run<?, ?> build;

    /**
     * Instantiates a new Pit publisher.
     *
     * @param mutationStatsFile    the mutation stats file
     * @param minimumKillRatio     the minimum kill ratio
     * @param killRatioMustImprove the kill ratio must improve
     */
    protected PitPublisher(String mutationStatsFile, float minimumKillRatio, boolean killRatioMustImprove) {
        this.mutationStatsFile = mutationStatsFile;
        this.killRatioMustImprove = killRatioMustImprove;
        this.minimumKillRatio = minimumKillRatio;
        updateBuildConditions();
    }

    /**
     * Rebuild {@link #buildConditions} from the current {@link #minimumKillRatio} and {@link #killRatioMustImprove}.
     * <p>
     * Jenkins creates the publisher with the no-argument constructor and only afterwards calls the setters, so the
     * conditions have to follow the settings whenever one of them changes. Otherwise they keep the constructor's
     * defaults (no minimum, no improvement needed) and the build never fails.
     */
    private void updateBuildConditions() {
        final List<Condition> conditions = new ArrayList<>();
        conditions.add(percentageThreshold(minimumKillRatio));
        if (killRatioMustImprove) {
            conditions.add(mustImprove());
        }
        this.buildConditions = conditions;
    }

    /**
     * Jobs saved by earlier versions stored conditions built from the constructor's defaults, even though the
     * configured values were stored correctly next to them. Rebuild the conditions when such a job is loaded so
     * the saved settings take effect without having to re-save the job.
     *
     * @return this
     */
    protected Object readResolve() {
        updateBuildConditions();
        return this;
    }

    /**
     * Instantiates a new Pit publisher with Default-Values.
     * <p>
     * {@link #mutationStatsFile} is set to {@code **{@literal /}target/pit-reports/**{@literal /}mutations.xml},
     * {@link #minimumKillRatio} is set to {@code 0.0},
     * {@link #killRatioMustImprove} is set to {@code false},
     */
    @DataBoundConstructor
    public PitPublisher() {
        this("**/target/pit-reports/**/mutations.xml", 0, false);
    }

    @DataBoundSetter
    public void setMutationStatsFile(final String mutationStatsFile) {
        this.mutationStatsFile = mutationStatsFile;
    }

    @DataBoundSetter
    public void setMinimumKillRatio(final float minimumKillRatio) {
        this.minimumKillRatio = minimumKillRatio;
        updateBuildConditions();
    }

    @DataBoundSetter
    public void setKillRatioMustImprove(final boolean killRatioMustImprove) {
        this.killRatioMustImprove = killRatioMustImprove;
        updateBuildConditions();
    }

    @Override
    public void perform(@Nonnull Run<?, ?> build, @Nonnull FilePath workspace, @Nonnull Launcher launcher, @Nonnull TaskListener listener) throws InterruptedException, IOException {
        this.listener = listener;
        this.build = build;

        Result result = build.getResult();
        if (build instanceof AbstractBuild<?, ?> && result != null && result.isBetterOrEqualTo(Result.UNSTABLE)) {
            AbstractBuild<?, ?> abstractBuild = (AbstractBuild<?, ?>) build;
            this.listener.getLogger().println("Looking for PIT reports in " + abstractBuild.getModuleRoot().getRemote());

            final FilePath[] moduleRoots = abstractBuild.getModuleRoots();
            final boolean multipleModuleRoots = moduleRoots != null && moduleRoots.length > 1;
            final FilePath moduleRoot = multipleModuleRoots ? abstractBuild.getWorkspace() : abstractBuild.getModuleRoot();
            if (moduleRoot == null) {
                this.listener.getLogger().println("Module root was returned as null");
                return;
            }

            ParseReportCallable fileCallable = new ParseReportCallable(mutationStatsFile);
            FilePath[] reports = moduleRoot.act(fileCallable);
            publishReports(reports, new FilePath(abstractBuild.getRootDir()), abstractBuild.getModuleRoot().getRemote());

            //publish latest reports
            PitBuildAction action = new PitBuildAction(abstractBuild);
            abstractBuild.addAction(action);
            abstractBuild.setResult(decideBuildResult(action));
        } else {
            this.listener.getLogger().println("Looking for PIT reports in " + workspace.getRemote());

            ParseReportCallable fileCallable = new ParseReportCallable(mutationStatsFile);
            FilePath[] reports = workspace.act(fileCallable);
            FilePath buildTarget = new FilePath(build.getRootDir());
            if (reports.length == 1) {
                copyMutationReports(reports[0], buildTarget, SINGLE_MODULE_REPORT_FOLDER);
            } else {
                publishReports(reports, buildTarget, workspace.getRemote());
            }
            PitBuildAction action = new PitBuildAction(build);
            build.addAction(action);
            build.setResult(decideBuildResult(action));
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Action getProjectAction(AbstractProject<?, ?> project) {
        return new PitProjectAction(project);
    }

    /**
     * Publish reports.
     *
     * @param reports     the reports
     * @param buildTarget the build target
     * @param base        the base path of the report location
     */
    void publishReports(FilePath[] reports, FilePath buildTarget, final String base) {
        final Set<String> usedModuleNames = new HashSet<>();
        for (int i = 0; i < reports.length; i++) {
            FilePath report = reports[i];
            listener.getLogger().println("Publishing mutation report: " + report.getRemote());

            final String moduleName = ModuleNames.makeUnique(
                ModuleNames.deriveModuleName(report.getRemote(), base, i), usedModuleNames, i);
            copyMutationReports(reports[i], buildTarget, String.format(MULTI_MODULE_REPORT_FORMAT, moduleName));
        }
    }

    private void copyMutationReports(FilePath source, FilePath buildTarget, String mutationFilePath) {
        final FilePath targetPath = new FilePath(buildTarget, mutationFilePath);
        try {
            FilePath parent = Optional.ofNullable(source.getParent()).orElseThrow(() -> new IOException());
            parent.copyRecursiveTo(targetPath);
        } catch (IOException e) {
            Util.displayIOException(e, listener);
            e.printStackTrace(listener.fatalError("Unable to copy coverage from " + source + " to " + buildTarget));
            build.setResult(Result.FAILURE);
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
    }

    /**
     * Decide build result result.
     *
     * @param action the action
     * @return the worst result from all conditions
     */
    public Result decideBuildResult(PitBuildAction action) {
        Result result = Result.SUCCESS;
        for (Condition condition : buildConditions) {
            Result conditionResult = condition.decideResult(action);
            result = conditionResult.isWorseThan(result) ? conditionResult : result;
        }
        return result;
    }


    /**
     * Required by plugin config
     *
     * @return the minimum kill ratio
     */
    public float getMinimumKillRatio() {
        return minimumKillRatio;
    }

    /**
     * Required by plugin config
     *
     * @return the kill ratio must improve
     */
    public boolean getKillRatioMustImprove() {
        return killRatioMustImprove;
    }

    /**
     * Required by plugin config
     *
     * @return the mutation stats file
     */
    public String getMutationStatsFile() {
        return mutationStatsFile;
    }

    Condition percentageThreshold(final float percentage) {
        return new PercentageThresholdCondition(percentage);
    }

    class PercentageThresholdCondition implements Condition {
        private final float percentage;

        PercentageThresholdCondition(float percentage) {
            super();
            this.percentage = percentage;
        }

        @Override
        public Result decideResult(PitBuildAction action) {
            MutationStats stats = action.getReport().getMutationStats();
            dologging(stats);
            return stats.getKillPercent() >= percentage ? Result.SUCCESS : Result.FAILURE;
        }

        void dologging(MutationStats stats) {
            listener.getLogger().println("Kill ratio is " + stats.getKillPercent() + "% (" + stats.getKillCount()
                + "  " + stats.getTotalMutations() + ")");
        }
    }

    class MustImproveCondition implements Condition {
        @Override
        public Result decideResult(final PitBuildAction action) {
            PitBuildAction previousAction = action.getPreviousAction();
            if (previousAction != null) {
                MutationStats previousStats = previousAction.getReport().getMutationStats();
                logInfo(action, previousStats);
                return action.getReport().getMutationStats().getKillPercent() >= previousStats.getKillPercent() ? Result.SUCCESS
                    : Result.UNSTABLE;
            } else {
                return Result.SUCCESS;
            }
        }

        void logInfo(final PitBuildAction action, MutationStats stats) {
            listener.getLogger().println("Previous kill ratio was " + stats.getKillPercent() + "%");
            listener.getLogger()
                .println("This kill ration is " + action.getReport().getMutationStats().getKillPercent() + "%");
        }
    }

    Condition mustImprove() {
        return new MustImproveCondition();
    }

    @Override
    public BuildStepMonitor getRequiredMonitorService() {
        return BuildStepMonitor.BUILD;
    }

    /**
     * The type Descriptor.
     */
    @Extension
    @Symbol("pitmutation")
    public static class DescriptorImpl extends BuildStepDescriptor<Publisher> {

        /**
         * Instantiates a new Descriptor.
         */
        public DescriptorImpl() {
            super(PitPublisher.class);
        }

        @Override
        public String getDisplayName() {
            return Messages.PitPublisher_DisplayName();
        }

        @Override
        public boolean isApplicable(Class<? extends AbstractProject> aClass) {
            return true;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean configure(StaplerRequest req, JSONObject formData) throws FormException {
            req.bindParameters(this, "pitmutation");
            save();
            return super.configure(req, formData);
        }
    }

    /**
     * The type Parse report callable.
     */
    public static class ParseReportCallable implements FilePath.FileCallable<FilePath[]> {

        private static final long serialVersionUID = 1L;

        private final String reportFilePath;

        /**
         * Instantiates a new Parse report callable.
         *
         * @param reportFilePath the report file path
         */
        public ParseReportCallable(String reportFilePath) {
            this.reportFilePath = reportFilePath;
        }

        @Override
        public FilePath[] invoke(File f, VirtualChannel channel) throws IOException, InterruptedException {
            FilePath[] r = new FilePath(f).list(reportFilePath);
            if (r.length < 1) {
                throw new IOException("No reports found at location:" + reportFilePath);
            }
            return r;
        }

        @Override
        public void checkRoles(RoleChecker roleChecker) throws SecurityException {

        }
    }
}
