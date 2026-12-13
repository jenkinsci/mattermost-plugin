package jenkins.plugins.mattermost.e2e;

import hudson.model.Result;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.json.JSONObject;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import java.util.UUID;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end tests for the {@code mattermostNotify} pipeline step, talking to a real
 * Mattermost server started with Testcontainers.
 *
 * <p>These tests are skipped unless {@code -Dmattermost.e2e=true} (or the environment
 * variable {@code MATTERMOST_E2E=true}) is set. They need a working Docker daemon.
 */
public class NotifyStepE2ETest {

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
  public void notifyStepPostsTheSuccessNotification() throws Exception {
    JSONObject channel = server.createChannel();
    String webhook = server.createIncomingWebhook(channel.getString("id"));
    String marker = "e2e-notify-" + UUID.randomUUID();

    WorkflowJob job = jenkins.jenkins.createProject(WorkflowJob.class, "e2e-notify-success");
    job.setDefinition(new CpsFlowDefinition(
        "currentBuild.result = 'SUCCESS'\n"
            + "mattermostNotify channel: '#" + channel.getString("name") + "', "
            + "endpoint: '" + webhook + "', "
            + "customMessage: '" + marker + "'",
        true));

    WorkflowRun run = jenkins.assertBuildStatusSuccess(job.scheduleBuild2(0).get());

    JSONObject post = server.awaitPost(channel.getString("id"),
        candidate -> {
          String value = MattermostServer.attachmentFieldValue(candidate);
          return value != null && value.contains(marker);
        });

    String field = MattermostServer.attachmentFieldValue(post);
    assertNotNull("post has no attachment: " + post, MattermostServer.attachmentOf(post));
    assertTrue(field, field.contains(job.getFullDisplayName()));
    assertTrue(field, field.contains(":white_check_mark: Success"));
    assertTrue(field, field.contains("[Open](" + jenkins.getURL() + run.getUrl() + ")"));
  }

  @Test(timeout = 180_000)
  public void notifyStepPostsTheFailureNotification() throws Exception {
    JSONObject channel = server.createChannel();
    String webhook = server.createIncomingWebhook(channel.getString("id"));
    String marker = "e2e-notify-" + UUID.randomUUID();

    WorkflowJob job = jenkins.jenkins.createProject(WorkflowJob.class, "e2e-notify-failure");
    job.setDefinition(new CpsFlowDefinition(
        "currentBuild.result = 'FAILURE'\n"
            + "mattermostNotify channel: '#" + channel.getString("name") + "', "
            + "endpoint: '" + webhook + "', "
            + "customMessage: '" + marker + "'",
        true));

    WorkflowRun run = jenkins.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0).get());

    JSONObject post = server.awaitPost(channel.getString("id"),
        candidate -> {
          String value = MattermostServer.attachmentFieldValue(candidate);
          return value != null && value.contains(marker);
        });

    String field = MattermostServer.attachmentFieldValue(post);
    assertTrue(field, field.contains(":no_entry_sign: Failure"));
    assertTrue(field, field.contains("[Open](" + jenkins.getURL() + run.getUrl() + ")"));
  }
}
