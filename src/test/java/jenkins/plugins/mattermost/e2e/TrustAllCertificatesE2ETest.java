package jenkins.plugins.mattermost.e2e;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import hudson.model.Result;
import hudson.model.Run;
import jenkins.model.Jenkins;
import jenkins.plugins.mattermost.MattermostNotifier;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.json.JSONObject;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end test for the global "trust all certificates" option.
 *
 * <p>A TLS proxy with a certificate that is generated at runtime sits in front of the real
 * Mattermost incoming webhook. Without the option Jenkins refuses the self-signed certificate
 * before a single byte reaches Mattermost; with the option enabled the post arrives in the
 * channel, which proves the payload went through the real server.
 *
 * <p>These tests are skipped unless {@code -Dmattermost.e2e=true} (or the environment
 * variable {@code MATTERMOST_E2E=true}) is set. They need a working Docker daemon.
 */
public class TrustAllCertificatesE2ETest {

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

  @After
  public void disableTrustAllCertificates() {
    MattermostNotifier.DescriptorImpl descriptor =
        Jenkins.get().getDescriptorByType(MattermostNotifier.DescriptorImpl.class);
    if (descriptor != null) {
      descriptor.setTrustAllCertificates(false);
    }
  }

  @Test(timeout = 180_000)
  public void selfSignedEndpointNeedsTrustAllCertificates() throws Exception {
    JSONObject channel = server.createChannel();
    String channelId = channel.getString("id");
    String webhook = server.createIncomingWebhook(channelId);
    String channelName = "#" + channel.getString("name");
    String deniedMarker = "denied-" + UUID.randomUUID();
    String trustedMarker = "trusted-" + UUID.randomUUID();

    try (ForwardingTlsServer proxy = new ForwardingTlsServer(webhook)) {
      String endpoint = proxy.endpoint();

      WorkflowJob denied = pipeline(jenkins, "trust-all-denied", endpoint, channelName, deniedMarker);
      Run<?, ?> deniedBuild = jenkins.assertBuildStatus(Result.FAILURE, denied.scheduleBuild2(0).get());
      jenkins.assertLogContains("Mattermost notification failed", deniedBuild);
      assertEquals("the self-signed certificate must be rejected during the TLS handshake, "
          + "before the payload reaches Mattermost", 0, proxy.forwarded());

      Jenkins.get().getDescriptorByType(MattermostNotifier.DescriptorImpl.class)
          .setTrustAllCertificates(true);

      WorkflowJob trusted = pipeline(jenkins, "trust-all-trusted", endpoint, channelName, trustedMarker);
      jenkins.assertBuildStatusSuccess(trusted.scheduleBuild2(0).get());

      JSONObject post = server.awaitPost(channelId,
          candidate -> trustedMarker.equals(candidate.optString("message")));
      assertEquals(trustedMarker + " attachment", MattermostServer.attachmentFieldValue(post));
      assertTrue("the proxy did not forward the post to Mattermost", proxy.forwarded() > 0);
      assertTrue("the denied post must never reach the channel",
          server.posts(channelId).stream()
              .noneMatch(candidate -> deniedMarker.equals(candidate.optString("message"))));
    }
  }

  private static WorkflowJob pipeline(JenkinsRule jenkins, String name, String endpoint,
      String channel, String marker) throws Exception {
    WorkflowJob job = jenkins.jenkins.createProject(WorkflowJob.class, name);
    job.setDefinition(new CpsFlowDefinition(
        "mattermostSend(message: '" + marker + " attachment', "
            + "text: '" + marker + "', "
            + "channel: '" + channel + "', "
            + "endpoint: '" + endpoint + "', "
            + "failOnError: true)",
        true));
    return job;
  }

  /**
   * Minimal TLS server with a certificate that is generated at runtime. Every POST body is
   * forwarded verbatim to the real Mattermost webhook and the upstream answer is relayed.
   */
  private static final class ForwardingTlsServer implements AutoCloseable {
    private final Path keystoreDirectory;
    private final Path keystore;
    private final HttpsServer server;
    private final URI target;
    private final AtomicInteger forwarded = new AtomicInteger();
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private ForwardingTlsServer(String webhookUrl) throws Exception {
      keystoreDirectory = Files.createTempDirectory("mattermost-e2e-tls");
      keystore = keystoreDirectory.resolve("keystore.p12");
      generateKeystore(keystore);
      target = URI.create(webhookUrl);
      server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
      server.setHttpsConfigurator(new HttpsConfigurator(createServerSslContext(keystore)));
      server.createContext("/", exchange -> {
        try (exchange) {
          byte[] body = exchange.getRequestBody().readAllBytes();
          HttpRequest request = HttpRequest.newBuilder(target)
              .timeout(Duration.ofSeconds(30))
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofByteArray(body))
              .build();
          HttpResponse<String> response;
          try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            respond(exchange, 502, "interrupted while forwarding to " + target);
            return;
          } catch (IOException e) {
            respond(exchange, 502, "forwarding to " + target + " failed: " + e);
            return;
          }
          forwarded.incrementAndGet();
          respond(exchange, response.statusCode(), response.body());
        }
      });
      server.start();
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
        throws IOException {
      byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status, payload.length == 0 ? -1 : payload.length);
      if (payload.length > 0) {
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(payload);
        }
      }
    }

    private String endpoint() {
      return "https://localhost:" + server.getAddress().getPort() + "/hooks/forwarded";
    }

    private int forwarded() {
      return forwarded.get();
    }

    @Override
    public void close() throws Exception {
      server.stop(0);
      try (Stream<Path> files = Files.walk(keystoreDirectory)) {
        files.sorted(Comparator.reverseOrder()).forEach(path -> {
          try {
            Files.deleteIfExists(path);
          } catch (IOException e) {
            // best effort, the directory lives in the temporary directory
          }
        });
      }
    }
  }

  private static void generateKeystore(Path keystore) throws Exception {
    File keytool = new File(new File(System.getProperty("java.home"), "bin"), "keytool");
    Process process = new ProcessBuilder(
        keytool.getAbsolutePath(),
        "-genkeypair",
        "-alias", "test",
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "2",
        "-dname", "CN=localhost",
        "-ext", "SAN=dns:localhost,ip:127.0.0.1",
        "-storetype", "PKCS12",
        "-storepass", "changeit",
        "-keypass", "changeit",
        "-noprompt",
        "-keystore", keystore.toString())
        .redirectErrorStream(true)
        .start();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    int exitCode = process.waitFor();
    assertEquals("keytool failed: " + output, 0, exitCode);
  }

  private static SSLContext createServerSslContext(Path keystore) throws Exception {
    char[] password = "changeit".toCharArray();
    KeyStore keyStore = KeyStore.getInstance("PKCS12");
    try (InputStream in = Files.newInputStream(keystore)) {
      keyStore.load(in, password);
    }
    KeyManagerFactory keyManagerFactory =
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    keyManagerFactory.init(keyStore, password);
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(keyManagerFactory.getKeyManagers(), null, null);
    return context;
  }
}
