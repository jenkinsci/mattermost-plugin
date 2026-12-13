package jenkins.plugins.mattermost;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class MattermostApiTest {

  @Test
  public void returnsUserIdForKnownEmail() throws Exception {
    try (MattermostApiStub stub = new MattermostApiStub().addUser("jane@example.com", "user-id-1")) {
      assertEquals(
          "user-id-1",
          MattermostApi.userIdFromEmail(stub.baseUrl(), "secret-token", "jane@example.com"));
    }
  }

  @Test
  public void returnsNullForUnknownEmail() throws Exception {
    try (MattermostApiStub stub = new MattermostApiStub()) {
      assertNull(
          MattermostApi.userIdFromEmail(stub.baseUrl(), "secret-token", "unknown@example.com"));
    }
  }

  @Test
  public void throwsIOExceptionOnServerError() throws Exception {
    try (MattermostApiStub stub = new MattermostApiStub()) {
      stub.forceStatus(500, "{\"message\":\"boom\"}");

      IOException exception =
          assertThrows(
              IOException.class,
              () -> MattermostApi.userIdFromEmail(stub.baseUrl(), "secret-token", "jane@example.com"));

      assertTrue(exception.getMessage().contains("500"));
      assertTrue(exception.getMessage().contains("boom"));
      assertFalse(exception.getMessage().contains("secret-token"));
    }
  }

  @Test
  public void sendsBearerToken() throws Exception {
    try (MattermostApiStub stub = new MattermostApiStub().addUser("jane@example.com", "user-id-1")) {
      MattermostApi.userIdFromEmail(stub.baseUrl(), "secret-token", "jane@example.com");

      assertEquals("Bearer secret-token", stub.authorizationHeaders.poll());
    }
  }

  @Test
  public void encodesEmailInPath() throws Exception {
    try (MattermostApiStub stub = new MattermostApiStub().addUser("jane+doe@example.com", "user-id-2")) {
      assertEquals(
          "user-id-2",
          MattermostApi.userIdFromEmail(stub.baseUrl(), "secret-token", "jane+doe@example.com"));

      assertEquals(
          "/api/v4/users/email/jane%2Bdoe%40example.com", stub.rawPaths.poll());
    }
  }
}
