package jenkins.plugins.mattermost.e2e;

import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import jenkins.plugins.mattermost.CommitInfoChoice;
import jenkins.plugins.mattermost.MattermostNotifier;
import org.json.JSONObject;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import java.util.UUID;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end test for the status shown in build start notifications.
 *
 * <p>A build that has just started has no {@link hudson.model.Result} yet. That used to
 * render as {@code :question: Unknown}; it has to be {@code :hourglass_flowing_sand: Started}.
 *
 * <p>These tests are skipped unless {@code -Dmattermost.e2e=true} (or the environment
 * variable {@code MATTERMOST_E2E=true}) is set. They need a working Docker daemon.
 */
public class StartedStatusE2ETest {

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
  public void startNotificationShowsStartedStatus() throws Exception {
    JSONObject channel = server.createChannel();
    String webhook = server.createIncomingWebhook(channel.getString("id"));
    String marker = "e2e-started-" + UUID.randomUUID();

    FreeStyleProject project = jenkins.createFreeStyleProject("e2e-started-status");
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
        false,          // notifySuccess
        false,          // notifyUnstable
        false,          // notifyBackToNormal
        false,          // notifyRepeatedFailure
        false,          // includeTestSummary
        CommitInfoChoice.NONE,
        false,          // includeCustomAttachmentMessage
        null,
        true,           // includeCustomMessage
        marker));

    FreeStyleBuild build = project.scheduleBuild2(0).get();
    jenkins.assertBuildStatusSuccess(build);

    // The custom message is the post text, the status is the first attachment field.
    JSONObject post = server.awaitPost(channel.getString("id"),
        candidate -> marker.equals(candidate.optString("message")));

    String status = MattermostServer.attachmentFieldValue(post);
    assertNotNull("start post has no attachment field: " + post, status);
    assertTrue("expected the Started status in: " + status,
        status.contains(":hourglass_flowing_sand: Started"));
    assertFalse("the Started status must not fall back to Unknown: " + status,
        status.contains("Unknown"));
  }
}
