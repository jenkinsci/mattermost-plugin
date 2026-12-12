package jenkins.plugins.mattermost.e2e;

import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import jenkins.plugins.mattermost.CommitInfoChoice;
import jenkins.plugins.mattermost.MattermostNotifier;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.json.JSONObject;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end tests that talk to a real Mattermost server started with Testcontainers.
 *
 * <p>These tests are skipped unless {@code -Dmattermost.e2e=true} (or the environment
 * variable {@code MATTERMOST_E2E=true}) is set. They need a working Docker daemon.
 */
public class MattermostE2ETest {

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
  public void mattermostSendStepPostsTheMessage() throws Exception {
    JSONObject channel = server.createChannel();
    String webhook = server.createIncomingWebhook(channel.getString("id"));
    String marker = "e2e-pipeline-" + UUID.randomUUID();

    WorkflowJob job = jenkins.jenkins.createProject(WorkflowJob.class, "e2e-pipeline");
    job.setDefinition(new CpsFlowDefinition(
        "mattermostSend(message: 'pipeline attachment', "
            + "text: '" + marker + "', "
            + "channel: '#" + channel.getString("name") + "', "
            + "endpoint: '" + webhook + "', "
            + "color: 'good')",
        true));

    jenkins.assertBuildStatusSuccess(job.scheduleBuild2(0).get());

    JSONObject post = server.awaitPost(channel.getString("id"),
        candidate -> marker.equals(candidate.optString("message")));

    assertEquals("pipeline attachment", MattermostServer.attachmentFieldValue(post));
    JSONObject attachment = MattermostServer.attachmentOf(post);
    assertNotNull("post has no attachment: " + post, attachment);
    assertEquals("good", attachment.optString("color"));
  }

  @Test(timeout = 180_000)
  public void freestyleNotifierPostsStartAndSuccess() throws Exception {
    JSONObject channel = server.createChannel();
    String webhook = server.createIncomingWebhook(channel.getString("id"));

    FreeStyleProject project = jenkins.createFreeStyleProject("e2e-freestyle");
    project.getPublishersList().add(new MattermostNotifier(
        webhook,
        "#" + channel.getString("name"),
        "",
        "http://localhost:8080/",
        "",
        true,           // startNotification
        false,          // notifyAborted
        false,          // notifyFailure
        false,          // notifyNotBuilt
        true,           // notifySuccess
        false,          // notifyUnstable
        false,          // notifyBackToNormal
        false,          // notifyRepeatedFailure
        false,          // includeTestSummary
        CommitInfoChoice.NONE,
        false,          // includeCustomAttachmentMessage
        null,
        true,           // includeCustomMessage
        "e2e-freestyle-$BUILD_NUMBER"));

    FreeStyleBuild build = project.scheduleBuild2(0).get();
    jenkins.assertBuildStatusSuccess(build);

    String marker = "e2e-freestyle-" + build.getNumber();
    List<JSONObject> posts = server.awaitPosts(channel.getString("id"),
        candidate -> marker.equals(candidate.optString("message")), 2);
    assertEquals("expected a start and a success notification: " + posts, 2, posts.size());

    JSONObject success = null;
    for (JSONObject post : posts) {
      String attachment = MattermostServer.attachmentFieldValue(post);
      if (attachment != null && attachment.contains(":white_check_mark: Success")) {
        success = post;
      }
    }
    assertNotNull("no post contains the success status: " + posts, success);
    assertTrue(MattermostServer.attachmentFieldValue(success).contains(":white_check_mark: Success"));
  }
}
