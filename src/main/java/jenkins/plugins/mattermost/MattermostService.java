package jenkins.plugins.mattermost;

public interface MattermostService {
  boolean publish(String message);

  boolean publish(String message, String color);

  boolean publish(String message, String text, String color);

  default boolean publish(String message, String text, String color, String rootId) {
    return publish(message, text, color);
  }
}
