package jenkins.plugins.mattermost.workflow;

import hudson.model.Result;
import hudson.util.Secret;
import jenkins.model.Jenkins;
import jenkins.plugins.mattermost.MattermostApiStub;
import jenkins.plugins.mattermost.MattermostNotifier;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;

public class MattermostUserIdFromEmailStepTest {

  @Rule public JenkinsRule jenkinsRule = new JenkinsRule();

  @Test
  public void resolvesUserIdInPipeline() throws Exception {
    try (MattermostApiStub stub =
        new MattermostApiStub().addUser("jane@example.com", "resolved-user-id")) {
      configureApi(stub, "test-token");

      WorkflowRun run =
          jenkinsRule.assertBuildStatusSuccess(
              runPipeline(
                  "def id = mattermostUserIdFromEmail(email: 'jane@example.com'); currentBuild.description = \"id=${id}\""));

      assertEquals("id=resolved-user-id", run.getDescription());
      assertEquals("Bearer test-token", stub.authorizationHeaders.poll());
    }
  }

  @Test
  public void failsWhenEmailIsUnknown() throws Exception {
    try (MattermostApiStub stub = new MattermostApiStub()) {
      configureApi(stub, "test-token");

      WorkflowRun run =
          jenkinsRule.assertBuildStatus(
              Result.FAILURE,
              runPipeline("mattermostUserIdFromEmail(email: 'unknown@example.com')"));

      jenkinsRule.assertLogContains(
          "No Mattermost user found for email unknown@example.com", run);
    }
  }

  @Test
  public void failsWhenApiIsNotConfigured() throws Exception {
    WorkflowRun run =
        jenkinsRule.assertBuildStatus(
            Result.FAILURE,
            runPipeline("mattermostUserIdFromEmail(email: 'jane@example.com')"));

    jenkinsRule.assertLogContains(
        "Mattermost API URL and API token must be configured", run);
  }

  private WorkflowRun runPipeline(String script) throws Exception {
    WorkflowJob job =
        jenkinsRule.jenkins.createProject(WorkflowJob.class, "workflow-" + System.nanoTime());
    job.setDefinition(new CpsFlowDefinition(script, true));
    return job.scheduleBuild2(0).get();
  }

  private void configureApi(MattermostApiStub stub, String token) {
    MattermostNotifier.DescriptorImpl descriptor =
        Jenkins.get().getDescriptorByType(MattermostNotifier.DescriptorImpl.class);
    descriptor.setApiUrl(stub.baseUrl());
    descriptor.setApiToken(Secret.fromString(token));
  }
}
