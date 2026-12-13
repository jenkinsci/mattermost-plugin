package jenkins.plugins.mattermost;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Minimal client for the Mattermost REST API.
 *
 * <p>The API token is never logged. Request failures are reported with the HTTP status and
 * (truncated) response body so that pipeline users can diagnose configuration problems.</p>
 */
public final class MattermostApi {

  private static final int TIMEOUT_MILLIS = 10_000;
  private static final int MAX_ERROR_BODY_LENGTH = 500;

  private MattermostApi() {}

  /**
   * Resolves the Mattermost user id for an email address.
   *
   * @param apiUrl base URL of the Mattermost server, e.g. {@code https://mattermost.example.com}
   * @param apiToken bot or personal access token with permission to read users
   * @param email email address to look up
   * @return the user id, or {@code null} when Mattermost does not know the email address
   * @throws IOException when the request fails or Mattermost returns an unexpected response
   */
  public static String userIdFromEmail(String apiUrl, String apiToken, String email)
      throws IOException {
    String baseUrl = apiUrl.endsWith("/") ? apiUrl.substring(0, apiUrl.length() - 1) : apiUrl;
    String encodedEmail = URLEncoder.encode(email, StandardCharsets.UTF_8).replace("+", "%20");

    HttpURLConnection connection;
    try {
      URI uri = URI.create(baseUrl + "/api/v4/users/email/" + encodedEmail);
      connection = (HttpURLConnection) uri.toURL().openConnection();
    } catch (IllegalArgumentException e) {
      throw new IOException("Invalid Mattermost API URL: " + apiUrl, e);
    }
    try {
      connection.setRequestMethod("GET");
      connection.setConnectTimeout(TIMEOUT_MILLIS);
      connection.setReadTimeout(TIMEOUT_MILLIS);
      connection.setRequestProperty("Authorization", "Bearer " + apiToken);
      connection.setRequestProperty("Accept", "application/json");

      int status = connection.getResponseCode();
      if (status == HttpURLConnection.HTTP_NOT_FOUND) {
        return null;
      }
      if (status != HttpURLConnection.HTTP_OK) {
        String body = truncate(readBody(connection.getErrorStream()));
        throw new IOException(
            "Mattermost API request for user "
                + email
                + " failed with HTTP status "
                + status
                + (body.isEmpty() ? "" : ": " + body));
      }

      JSONObject json = new JSONObject(readBody(connection.getInputStream()));
      String id = json.optString("id", null);
      if (id == null || id.isEmpty()) {
        throw new IOException(
            "Mattermost API response for user " + email + " did not contain a user id");
      }
      return id;
    } finally {
      connection.disconnect();
    }
  }

  private static String readBody(InputStream stream) throws IOException {
    if (stream == null) {
      return "";
    }
    try (InputStream in = stream) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
    }
  }

  private static String truncate(String body) {
    return body.length() > MAX_ERROR_BODY_LENGTH
        ? body.substring(0, MAX_ERROR_BODY_LENGTH) + "..."
        : body;
  }
}
