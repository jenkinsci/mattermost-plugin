package jenkins.plugins.mattermost.e2e;

import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.Result;
import hudson.tasks.Shell;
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

/**
 * End-to-end tests for the per-result custom messages: a real Mattermost server
 * receives the notification and the post body must carry the message that
 * belongs to the build result.
 *
 * <p>These tests are skipped unless {@code -Dmattermost.e2e=true} (or the environment
 * variable {@code MATTERMOST_E2E=true}) is set. They need a working Docker daemon.
 */
public class PerResultMessageE2ETest {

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

  /**
   * A notifier with both per-result messages set, but without the generic custom
   * message, so the result-specific messages have to be used.
   */
  private static MattermostNotifier notifier(String webhook, String channelName,
      boolean notifySuccess, boolean notifyFailure) {
    return new MattermostNotifier(
        webhook,
        "#" + channelName,
        "",
        "http://localhost:8080/",
        "",
        false,          // startNotification
        false,          // notifyAborted
        notifyFailure,
        false,          // notifyNotBuilt
        notifySuccess,
        false,          // notifyUnstable
        false,          // notifyBackToNormal
        false,          // notifyRepeatedFailure
        false,          // includeTestSummary
        CommitInfoChoice.NONE,
        false,          // includeCustomAttachmentMessage
        null,
        false,          // includeCustomMessage
        null);
  }

  @Test(timeout = 180_000)
  public void successBuildPostsTheSuccessMessage() throws Exception {
    JSONObject channel = server.createChannel();
    String channelId = channel.getString("id");
    String webhook = server.createIncomingWebhook(channelId);
    String successMarker = "e2e-success-" + UUID.randomUUID();
    String failureMarker = "e2e-failure-" + UUID.randomUUID();

    FreeStyleProject project = jenkins.createFreeStyleProject("e2e-per-result-success");
    MattermostNotifier notifier = notifier(webhook, channel.getString("name"), true, false);
    notifier.setSuccessMessage(successMarker);
    notifier.setFailureMessage(failureMarker);
    project.getPublishersList().add(notifier);

    FreeStyleBuild build = project.scheduleBuild2(0).get();
    jenkins.assertBuildStatusSuccess(build);

    server.awaitPost(channelId,
        candidate -> successMarker.equals(candidate.optString("message")));

    for (JSONObject post : server.posts(channelId)) {
      assertFalse("a failure message was posted for a successful build: " + post,
          failureMarker.equals(post.optString("message")));
    }
  }

  @Test(timeout = 180_000)
  public void failureBuildPostsTheFailureMessage() throws Exception {
    JSONObject channel = server.createChannel();
    String channelId = channel.getString("id");
    String webhook = server.createIncomingWebhook(channelId);
    String successMarker = "e2e-success-" + UUID.randomUUID();
    String failureMarker = "e2e-failure-" + UUID.randomUUID();

    FreeStyleProject project = jenkins.createFreeStyleProject("e2e-per-result-failure");
    project.getBuildersList().add(new Shell("exit 1"));
    MattermostNotifier notifier = notifier(webhook, channel.getString("name"), false, true);
    notifier.setSuccessMessage(successMarker);
    notifier.setFailureMessage(failureMarker);
    project.getPublishersList().add(notifier);

    FreeStyleBuild build = project.scheduleBuild2(0).get();
    jenkins.assertBuildStatus(Result.FAILURE, build);

    server.awaitPost(channelId,
        candidate -> failureMarker.equals(candidate.optString("message")));
  }
}
