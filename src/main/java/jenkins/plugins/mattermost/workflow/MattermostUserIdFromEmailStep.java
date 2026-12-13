package jenkins.plugins.mattermost.workflow;

import edu.umd.cs.findbugs.annotations.NonNull;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import hudson.AbortException;
import hudson.Extension;
import hudson.Util;
import jenkins.model.Jenkins;
import jenkins.plugins.mattermost.MattermostApi;
import jenkins.plugins.mattermost.MattermostNotifier;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;
import org.kohsuke.stapler.DataBoundConstructor;

import java.util.Collections;
import java.util.Set;

/** Workflow step to resolve a Mattermost user id from an email address. */
public class MattermostUserIdFromEmailStep extends Step {

  private final @NonNull String email;

  @DataBoundConstructor
  public MattermostUserIdFromEmailStep(@NonNull String email) {
    this.email = email;
  }

  @NonNull
  public String getEmail() {
    return email;
  }

  @Override
  public StepExecution start(StepContext context) {
    return new MattermostUserIdFromEmailStepExecution(context, this);
  }

  @Extension
  public static class DescriptorImpl extends StepDescriptor {

    @Override
    public Set<? extends Class<?>> getRequiredContext() {
      return Collections.emptySet();
    }

    @Override
    public String getFunctionName() {
      return "mattermostUserIdFromEmail";
    }

    @Override
    public String getDisplayName() {
      return "Get Mattermost user id from email";
    }
  }

  public static class MattermostUserIdFromEmailStepExecution
      extends SynchronousNonBlockingStepExecution<String> {

    private static final long serialVersionUID = 1L;

    @SuppressFBWarnings("SE_TRANSIENT_FIELD_NOT_RESTORED")
    private final transient MattermostUserIdFromEmailStep step;

    protected MattermostUserIdFromEmailStepExecution(
        StepContext context, MattermostUserIdFromEmailStep step) {
      super(context);
      this.step = step;
    }

    @Override
    protected String run() throws Exception {
      Jenkins jenkins;
      try {
        jenkins = Jenkins.get();
      } catch (IllegalStateException e) {
        throw new AbortException("No Jenkins instance available: " + e.getMessage());
      }

      MattermostNotifier.DescriptorImpl descriptor =
          jenkins.getDescriptorByType(MattermostNotifier.DescriptorImpl.class);
      if (descriptor == null) {
        throw new AbortException("Mattermost plugin global configuration is not available.");
      }

      String apiUrl = Util.fixEmptyAndTrim(descriptor.getApiUrl());
      String apiToken =
          descriptor.getApiToken() == null
              ? null
              : Util.fixEmptyAndTrim(descriptor.getApiToken().getPlainText());
      if (apiUrl == null || apiToken == null) {
        throw new AbortException(
            "Mattermost API URL and API token must be configured in the global Mattermost plugin"
                + " configuration (Manage Jenkins > System).");
      }

      String userId = MattermostApi.userIdFromEmail(apiUrl, apiToken, step.getEmail());
      if (userId == null) {
        throw new AbortException("No Mattermost user found for email " + step.getEmail());
      }
      return userId;
    }
  }
}
