package jenkins.plugins.mattermost.e2e;

import org.json.JSONArray;
import org.json.JSONObject;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Starts a real Mattermost server (with Postgres) using Testcontainers and
 * exposes just enough of the REST API to drive the end-to-end tests.
 *
 * <p>Nothing here is a mock: the containers talk over a dedicated Docker
 * network, and posts are read back through {@code GET /api/v4/channels/{id}/posts}.
 */
public class MattermostServer implements AutoCloseable {

  static final String ADMIN_EMAIL = "e2e@example.com";
  static final String ADMIN_USERNAME = "e2e-admin";
  static final String ADMIN_PASSWORD = "Password123!";
  static final String TEAM_NAME = "e2e";
  static final int MATTERMOST_PORT = 8065;

  private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:15");
  private static final DockerImageName MATTERMOST_IMAGE =
      DockerImageName.parse("mattermost/mattermost-team-edition:12.2");

  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10))
      .build();

  private Network network;
  private GenericContainer<?> postgres;
  private GenericContainer<?> mattermost;

  private String token;
  private JSONObject team;
  private JSONObject adminUser;

  /** The tests only run when explicitly enabled, so the normal build stays fast and Docker-free. */
  public static boolean enabled() {
    return Boolean.getBoolean("mattermost.e2e")
        || "true".equalsIgnoreCase(System.getenv("MATTERMOST_E2E"));
  }

  public void start() {
    network = Network.newNetwork();

    postgres = new GenericContainer<>(POSTGRES_IMAGE)
        .withNetwork(network)
        .withNetworkAliases("postgres")
        .withEnv("POSTGRES_USER", "mmuser")
        .withEnv("POSTGRES_PASSWORD", "mostest")
        .withEnv("POSTGRES_DB", "mattermost")
        .withExposedPorts(5432)
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2)
            .withStartupTimeout(Duration.ofMinutes(1)));
    postgres.start();

    mattermost = new GenericContainer<>(MATTERMOST_IMAGE)
        .withNetwork(network)
        .withExposedPorts(MATTERMOST_PORT)
        .withEnv("MM_SQLSETTINGS_DRIVERNAME", "postgres")
        .withEnv("MM_SQLSETTINGS_DATASOURCE",
            "postgres://mmuser:mostest@postgres:5432/mattermost?sslmode=disable&connect_timeout=10")
        .withEnv("MM_SERVICESETTINGS_SITEURL", "http://localhost:" + MATTERMOST_PORT)
        .withEnv("MM_SERVICESETTINGS_ENABLEOPENSERVER", "true")
        .withEnv("MM_LOGSETTINGS_CONSOLELEVEL", "ERROR")
        .waitingFor(Wait.forHttp("/api/v4/system/ping")
            .forPort(MATTERMOST_PORT)
            .forStatusCode(200)
            .withStartupTimeout(Duration.ofMinutes(3)));
    mattermost.start();

    provision();
  }

  /** Creates the first user (which becomes the system admin), a team and an API token. */
  private void provision() {
    adminUser = new JSONObject(postJson("/api/v4/users", new JSONObject()
        .put("email", ADMIN_EMAIL)
        .put("username", ADMIN_USERNAME)
        .put("password", ADMIN_PASSWORD), false).body());

    HttpResponse<String> login = postJson("/api/v4/users/login", new JSONObject()
        .put("login_id", ADMIN_USERNAME)
        .put("password", ADMIN_PASSWORD), false);
    token = login.headers().firstValue("Token")
        .orElseThrow(() -> new IllegalStateException(
            "Mattermost login returned no Token header: " + login.body()));
    if (token.isEmpty()) {
      throw new IllegalStateException("Mattermost login returned an empty Token header");
    }

    team = new JSONObject(postJson("/api/v4/teams", new JSONObject()
        .put("name", TEAM_NAME)
        .put("display_name", "E2E")
        .put("type", "O"), true).body());
  }

  public String baseUrl() {
    return "http://" + mattermost.getHost() + ":" + mattermost.getMappedPort(MATTERMOST_PORT);
  }

  /** The id of the provisioned system admin user. */
  public String adminUserId() {
    return adminUser.getString("id");
  }

  /** The session token of the provisioned system admin user. */
  public String token() {
    return token;
  }

  /** Creates a uniquely named public channel in the E2E team and returns the channel JSON. */
  public JSONObject createChannel() {
    String name = "e2e-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    JSONObject channel = new JSONObject(postJson("/api/v4/channels", new JSONObject()
        .put("team_id", team.getString("id"))
        .put("name", name)
        .put("display_name", "E2E " + name)
        .put("type", "O"), true).body());
    if (!name.equals(channel.optString("name"))) {
      throw new IllegalStateException("Unexpected channel response: " + channel);
    }
    return channel;
  }

  /** Registers an incoming webhook for the channel and returns the URL Jenkins should post to. */
  public String createIncomingWebhook(String channelId) {
    JSONObject hook = new JSONObject(postJson("/api/v4/hooks/incoming", new JSONObject()
        .put("channel_id", channelId)
        .put("display_name", "Jenkins E2E")
        .put("description", "Created by the Mattermost plugin end-to-end test"), true).body());
    return baseUrl() + "/hooks/" + hook.getString("id");
  }

  /** Polls the channel until {@code expectedCount} posts match, or fails after 20 seconds. */
  public List<JSONObject> awaitPosts(String channelId, Predicate<JSONObject> matcher, int expectedCount) {
    long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    List<JSONObject> matching = Collections.emptyList();
    while (System.nanoTime() < deadline) {
      matching = posts(channelId).stream().filter(matcher).toList();
      if (matching.size() >= expectedCount) {
        return matching;
      }
      try {
        Thread.sleep(500);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while waiting for Mattermost posts", e);
      }
    }
    throw new AssertionError("Expected " + expectedCount + " post(s) matching the filter, found "
        + matching.size() + ". Channel posts: " + describe(posts(channelId)));
  }

  /** Polls the channel until exactly one post matches, or fails after 20 seconds. */
  public JSONObject awaitPost(String channelId, Predicate<JSONObject> matcher) {
    return awaitPosts(channelId, matcher, 1).get(0);
  }

  /** All posts in the channel, newest first. */
  public List<JSONObject> posts(String channelId) {
    String body = getJson("/api/v4/channels/" + channelId + "/posts?per_page=60").body();
    JSONObject response = new JSONObject(body);
    JSONObject byId = response.getJSONObject("posts");
    JSONArray order = response.getJSONArray("order");
    List<JSONObject> result = new ArrayList<>(order.length());
    for (int i = 0; i < order.length(); i++) {
      result.add(byId.getJSONObject(order.getString(i)));
    }
    return result;
  }

  /** The first attachment of a post, or null when the post has none. */
  public static JSONObject attachmentOf(JSONObject post) {
    JSONObject props = post.optJSONObject("props");
    if (props == null) {
      return null;
    }
    JSONArray attachments = props.optJSONArray("attachments");
    if (attachments == null || attachments.isEmpty()) {
      return null;
    }
    return attachments.getJSONObject(0);
  }

  /** The first attachment field value of a post, or null when there is none. */
  public static String attachmentFieldValue(JSONObject post) {
    JSONObject attachment = attachmentOf(post);
    if (attachment == null) {
      return null;
    }
    JSONArray fields = attachment.optJSONArray("fields");
    if (fields == null || fields.isEmpty()) {
      return null;
    }
    return fields.getJSONObject(0).optString("value");
  }

  private static String describe(List<JSONObject> posts) {
    List<String> lines = new ArrayList<>();
    for (JSONObject post : posts) {
      lines.add("{message=" + post.optString("message")
          + ", props=" + post.optJSONObject("props") + "}");
    }
    return lines.toString();
  }

  private HttpResponse<String> postJson(String path, JSONObject payload, boolean authenticate) {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
        .timeout(Duration.ofSeconds(30))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(payload.toString()));
    if (authenticate) {
      builder.header("Authorization", "Bearer " + token);
    }
    return send(builder.build());
  }

  private HttpResponse<String> getJson(String path) {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
        .timeout(Duration.ofSeconds(30))
        .header("Authorization", "Bearer " + token)
        .GET();
    return send(builder.build());
  }

  private HttpResponse<String> send(HttpRequest request) {
    HttpResponse<String> response;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new IllegalStateException("HTTP request to " + request.uri() + " failed", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted during " + request.uri(), e);
    }
    if (response.statusCode() < 200 || response.statusCode() >= 300) {
      throw new IllegalStateException(request.method() + " " + request.uri() + " returned "
          + response.statusCode() + ": " + response.body());
    }
    return response;
  }

  @Override
  public void close() {
    // Best effort: a container may never have been started when startup failed.
    if (mattermost != null) {
      try {
        mattermost.stop();
      } catch (RuntimeException e) {
        // ignore, it is already gone
      }
      mattermost = null;
    }
    if (postgres != null) {
      try {
        postgres.stop();
      } catch (RuntimeException e) {
        // ignore, it is already gone
      }
      postgres = null;
    }
    if (network != null) {
      network.close();
      network = null;
    }
  }
}
