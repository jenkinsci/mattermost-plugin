package jenkins.plugins.mattermost.workflow;

import com.google.common.collect.ImmutableSet;
import edu.umd.cs.findbugs.annotations.NonNull;
import edu.umd.cs.findbugs.annotations.Nullable;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import hudson.AbortException;
import hudson.Extension;
import hudson.Util;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import jenkins.model.Jenkins;
import jenkins.plugins.mattermost.MattermostNotifier;
import jenkins.plugins.mattermost.MattermostService;
import jenkins.plugins.mattermost.StandardMattermostService;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import java.io.IOException;
import java.util.Set;

/**
 * Workflow step to send the predefined Mattermost notification for the current build.
 *
 * <p>The message is rendered from the current build, the same way the Freestyle post-build
 * notification does. Environment variables in the custom message are expanded; Token Macro
 * is not supported.
 */
public class MattermostNotifyStep extends Step {

  private String channel;
  private String endpoint;
  private String icon;
  private String customMessage;
  private boolean includeTestSummary;
  private boolean failOnError;

  @DataBoundConstructor
  public MattermostNotifyStep() {
  }

  public String getChannel() {
    return channel;
  }

  @DataBoundSetter
  public void setChannel(@Nullable String channel) {
    this.channel = Util.fixEmpty(channel);
  }

  public String getEndpoint() {
    return endpoint;
  }

  @DataBoundSetter
  public void setEndpoint(@Nullable String endpoint) {
    this.endpoint = Util.fixEmpty(endpoint);
  }

  public String getIcon() {
    return icon;
  }

  @DataBoundSetter
  public void setIcon(@Nullable String icon) {
    this.icon = Util.fixEmpty(icon);
  }

  public String getCustomMessage() {
    return customMessage;
  }

  @DataBoundSetter
  public void setCustomMessage(@Nullable String customMessage) {
    this.customMessage = Util.fixEmpty(customMessage);
  }

  public boolean isIncludeTestSummary() {
    return includeTestSummary;
  }

  @DataBoundSetter
  public void setIncludeTestSummary(boolean includeTestSummary) {
    this.includeTestSummary = includeTestSummary;
  }

  public boolean isFailOnError() {
    return failOnError;
  }

  @DataBoundSetter
  public void setFailOnError(boolean failOnError) {
    this.failOnError = failOnError;
  }

  @Override
  public StepExecution start(StepContext context) {
    return new MattermostNotifyStepExecution(context, this);
  }

  @Extension
  public static class DescriptorImpl extends StepDescriptor {

    @Override
    public Set<? extends Class<?>> getRequiredContext() {
      return ImmutableSet.of(Run.class, TaskListener.class);
    }

    @Override
    public String getFunctionName() {
      return "mattermostNotify";
    }

    @NonNull
    @Override
    public String getDisplayName() {
      return "Send predefined Mattermost notification";
    }
  }

  public static class MattermostNotifyStepExecution
          extends SynchronousNonBlockingStepExecution<Void> {

    private static final long serialVersionUID = 1L;

    @SuppressFBWarnings("SE_TRANSIENT_FIELD_NOT_RESTORED")
    private transient MattermostNotifyStep step;

    protected MattermostNotifyStepExecution(StepContext context, MattermostNotifyStep step) {
      super(context);
      this.step = step;
    }

    @Override
    protected Void run() throws Exception {
      Run<?, ?> run = getContext().get(Run.class);
      TaskListener listener = getContext().get(TaskListener.class);

      // default to global config values if not set in step, but allow step to
      // override all global settings
      Jenkins jenkins;
      // Jenkins.get() throws when no instance is available.
      try {
        jenkins = Jenkins.get();
      } catch (IllegalStateException ne) {
        listener.error(String.format("Mattermost notification failed with exception: %s", ne), ne);
        return null;
      }
      MattermostNotifier.DescriptorImpl mattermostDesc =
              jenkins.getDescriptorByType(MattermostNotifier.DescriptorImpl.class);
      if (mattermostDesc == null) {
        // junit test fallback
        mattermostDesc = (MattermostNotifier.DescriptorImpl) jenkins.getDescriptor("mattermostNotifier");
      }
      String endpoint =
              step.endpoint != null ? step.endpoint : mattermostDesc.getEndpoint().getPlainText();
      String channel = step.channel != null ? step.channel : mattermostDesc.getRoom();
      String icon =
              step.icon != null ? step.icon : (mattermostDesc.getIcon() != null ? mattermostDesc.getIcon() : "");
      String buildServerUrl = mattermostDesc.getBuildServerUrl();

      // placing in console log to simplify testing of retrieving values from global
      // config or from step field; also used for tests
      listener
              .getLogger()
              .printf(
                      "Mattermost Notify Pipeline step configured values from global config - connector: %s, icon: %s, channel: %s",
                      step.endpoint == null, step.icon == null, step.channel == null);

      String message =
              PredefinedMessage.createMessage(
                      run, buildServerUrl, step.includeTestSummary, expandCustomMessage(run, listener));
      MattermostService mattermostService = getMattermostService(endpoint, channel, icon);
      boolean publishSuccess = mattermostService.publish(message, "", getColor(run));
      if (!publishSuccess && step.failOnError) {
        throw new AbortException("Mattermost notification failed. See Jenkins logs for details.");
      } else if (!publishSuccess) {
        listener.error("Mattermost notification failed. See Jenkins logs for details.");
      }
      return null;
    }

    private String expandCustomMessage(Run<?, ?> run, TaskListener listener) {
      if (step.customMessage == null) {
        return "";
      }
      try {
        return run.getEnvironment(listener).expand(step.customMessage);
      } catch (IOException | InterruptedException e) {
        listener.error(
                String.format(
                        "Mattermost notification could not expand environment variables in the custom message: %s", e));
        return step.customMessage;
      }
    }

    static String getColor(Run<?, ?> run) {
      Result result = run.getResult();
      if (result == Result.SUCCESS) {
        return "good";
      } else if (result == Result.FAILURE) {
        return "danger";
      } else {
        return "warning";
      }
    }

    // streamline unit testing
    MattermostService getMattermostService(String endpoint, String channel, String icon) {
      return new StandardMattermostService(endpoint, channel, icon);
    }
  }
}
