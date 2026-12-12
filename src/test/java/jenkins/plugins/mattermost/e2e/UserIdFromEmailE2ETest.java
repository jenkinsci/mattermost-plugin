package jenkins.plugins.mattermost.e2e;

import hudson.model.Result;
import hudson.util.Secret;
import jenkins.model.Jenkins;
import jenkins.plugins.mattermost.MattermostNotifier;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import java.util.UUID;

import static org.junit.Assert.assertEquals;

/**
 * End-to-end test for the {@code mattermostUserIdFromEmail} step against a real Mattermost server.
 *
 * <p>These tests are skipped unless {@code -Dmattermost.e2e=true} (or the environment
 * variable {@code MATTERMOST_E2E=true}) is set. They need a working Docker daemon.
 */
public class UserIdFromEmailE2ETest {

  private static MattermostServer server;

  @Rule
  public JenkinsRule jenkins = new JenkinsRule();

  @BeforeClass
  public static void startMattermost() {
    Assume.assumeTrue(
        "Mattermost end-to-end tests are disabled; set -Dmattermost.e2e=true to run them",
        MattermostServer.enabled());
    server = new MattermostServer();
    server.start();
  }

  @AfterClass
  public static void stopMattermost() {
    if (server != null) {
      server.close();
      server = null;
    }
  }

  @Test(timeout = 180_000)
  public void resolvesUserIdInPipeline() throws Exception {
    configureApi();

    WorkflowRun run = jenkins.assertBuildStatusSuccess(runPipeline(
        "def id = mattermostUserIdFromEmail(email: '" + MattermostServer.ADMIN_EMAIL + "'); "
            + "currentBuild.description = \"id=${id}\""));

    assertEquals("id=" + server.adminUserId(), run.getDescription());
  }

  @Test(timeout = 180_000)
  public void failsWhenEmailIsUnknown() throws Exception {
    configureApi();
    String email = "unknown-" + UUID.randomUUID() + "@example.com";

    WorkflowRun run = jenkins.assertBuildStatus(
        Result.FAILURE,
        runPipeline("mattermostUserIdFromEmail(email: '" + email + "')"));

    jenkins.assertLogContains(email, run);
    jenkins.assertLogContains("No Mattermost user found for email " + email, run);
  }

  private WorkflowRun runPipeline(String script) throws Exception {
    WorkflowJob job =
        jenkins.jenkins.createProject(WorkflowJob.class, "e2e-email-" + System.nanoTime());
    job.setDefinition(new CpsFlowDefinition(script, true));
    return job.scheduleBuild2(0).get();
  }

  private void configureApi() {
    MattermostNotifier.DescriptorImpl descriptor =
        Jenkins.get().getDescriptorByType(MattermostNotifier.DescriptorImpl.class);
    descriptor.setApiUrl(server.baseUrl());
    descriptor.setApiToken(Secret.fromString(server.token()));
  }
}
