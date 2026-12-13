package jenkins.plugins.mattermost;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Minimal Mattermost REST API stub for tests.
 *
 * <p>Serves {@code /api/v4/users/email/{email}} and records the authorization header and raw
 * request paths so tests can verify what the client sent.</p>
 */
public class MattermostApiStub implements AutoCloseable {

  private static final String EMAIL_PATH = "/api/v4/users/email/";

  public final int port;
  public final BlockingQueue<String> authorizationHeaders = new LinkedBlockingQueue<>();
  public final BlockingQueue<String> rawPaths = new LinkedBlockingQueue<>();

  private final Map<String, String> userIdsByEmail = new ConcurrentHashMap<>();
  private final HttpServer server;
  private volatile int forcedStatus;
  private volatile String forcedBody = "";

  public MattermostApiStub() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    port = server.getAddress().getPort();
    server.createContext(
        EMAIL_PATH,
        exchange -> {
          try (exchange) {
            String rawPath = exchange.getRequestURI().getRawPath();
            authorizationHeaders.add(
                String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            rawPaths.add(rawPath);

            String email =
                URLDecoder.decode(
                    rawPath.substring(EMAIL_PATH.length()), StandardCharsets.UTF_8);

            int status;
            String body;
            if (forcedStatus != 0) {
              status = forcedStatus;
              body = forcedBody;
            } else if (userIdsByEmail.containsKey(email)) {
              status = 200;
              body =
                  "{\"id\":\"" + userIdsByEmail.get(email) + "\",\"email\":\"" + email + "\"}";
            } else {
              status = 404;
              body = "{\"id\":\"\",\"message\":\"Unable to find the existing user.\"}";
            }

            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, response.length);
            exchange.getResponseBody().write(response);
          }
        });
    server.start();
  }

  public MattermostApiStub addUser(String email, String userId) {
    userIdsByEmail.put(email, userId);
    return this;
  }

  public void forceStatus(int status, String body) {
    this.forcedStatus = status;
    this.forcedBody = body;
  }

  public String baseUrl() {
    return "http://localhost:" + port;
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
