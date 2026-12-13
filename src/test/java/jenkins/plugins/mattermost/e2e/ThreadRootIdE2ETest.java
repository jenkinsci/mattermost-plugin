package jenkins.plugins.mattermost.e2e;

import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.json.JSONObject;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end test for the {@code rootId} option of {@code mattermostSend}: a real
 * Mattermost server has to store the message as a reply in an existing thread.
 *
 * <p>Skipped unless {@code -Dmattermost.e2e=true} (or {@code MATTERMOST_E2E=true})
 * is set. It needs a working Docker daemon.
 */
public class ThreadRootIdE2ETest {

  private static MattermostServer server;

  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10))
      .build();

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
  public void mattermostSendStepPostsIntoTheThread() throws Exception {
    JSONObject channel = server.createChannel();
    String channelId = channel.getString("id");
    String webhook = server.createIncomingWebhook(channelId);

    // Incoming webhooks return no post id, so create the root post ourselves and
    // read the id back from the server, just like a real user would.
    String rootMarker = "e2e-root-" + UUID.randomUUID();
    postToWebhook(webhook, new JSONObject()
        .put("text", rootMarker)
        .put("channel", "#" + channel.getString("name")));

    JSONObject root = server.awaitPost(channelId,
        candidate -> rootMarker.equals(candidate.optString("message")));
    String rootId = root.getString("id");
    assertTrue("root post unexpectedly has a root_id: " + root,
        root.optString("root_id").isEmpty());

    String replyMarker = "e2e-reply-" + UUID.randomUUID();
    WorkflowJob job = jenkins.jenkins.createProject(WorkflowJob.class, "e2e-thread");
    job.setDefinition(new CpsFlowDefinition(
        "mattermostSend(message: 'thread reply', "
            + "text: '" + replyMarker + "', "
            + "channel: '#" + channel.getString("name") + "', "
            + "endpoint: '" + webhook + "', "
            + "rootId: '" + rootId + "')",
        true));

    jenkins.assertBuildStatusSuccess(job.scheduleBuild2(0).get());

    JSONObject reply = server.awaitPost(channelId,
        candidate -> replyMarker.equals(candidate.optString("message")));

    assertEquals("reply is not stored in the root post's thread: " + reply,
        rootId, reply.getString("root_id"));
    JSONObject rootAfterReply = server.posts(channelId).stream()
        .filter(candidate -> rootId.equals(candidate.optString("id")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("root post disappeared: " + rootId));
    assertTrue("root post must stay a root post: " + rootAfterReply,
        rootAfterReply.optString("root_id").isEmpty());
  }

  /** Posts a payload straight to an incoming webhook; no token is involved. */
  private void postToWebhook(String webhook, JSONObject payload) throws Exception {
    HttpRequest request = HttpRequest.newBuilder(URI.create(webhook))
        .timeout(Duration.ofSeconds(30))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
        .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200) {
      throw new IllegalStateException("POST " + webhook + " returned "
          + response.statusCode() + ": " + response.body());
    }
  }
}
