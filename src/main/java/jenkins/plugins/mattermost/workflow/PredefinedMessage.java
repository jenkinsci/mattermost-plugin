package jenkins.plugins.mattermost.workflow;

import hudson.Util;
import hudson.model.Run;
import hudson.tasks.test.AbstractTestResultAction;
import jenkins.plugins.mattermost.ActiveNotifier.MessageBuilder;

/**
 * Renders the predefined Mattermost notification message for a build, the same way the
 * Freestyle post-build step does.
 */
public final class PredefinedMessage {

  private PredefinedMessage() {
  }

  /**
   * Builds the notification message for the given build.
   *
   * @param run               the build to report on
   * @param buildServerUrl    the Jenkins root URL, used for the link to the build
   * @param includeTestSummary whether to append a test result summary
   * @param customMessage     an already environment-expanded custom message, may be {@code null}
   * @return the message to publish
   */
  public static String createMessage(
          Run<?, ?> run, String buildServerUrl, boolean includeTestSummary, String customMessage) {
    StringBuffer message = new StringBuffer();
    message.append(MessageBuilder.escapeDisplayName(run.getParent().getFullDisplayName()));
    message.append(" - ");
    message.append(MessageBuilder.escapeDisplayName(run.getDisplayName()));
    message.append(" ");
    message.append(MessageBuilder.escape(MessageBuilder.getStatusMessage(run)));
    message.append(" after ");
    message.append(getDuration(run));
    message.append(" [Open](").append(buildServerUrl).append(run.getUrl()).append(")");
    if (includeTestSummary) {
      appendTestSummary(message, run);
    }
    if (customMessage != null && !customMessage.isEmpty()) {
      message.append("\n");
      message.append(customMessage);
    }
    return message.toString();
  }

  private static String getDuration(Run<?, ?> run) {
    long duration = run.getDuration();
    if (duration == 0L) {
      return Util.getTimeSpanString(System.currentTimeMillis() - run.getStartTimeInMillis());
    }
    return Util.getTimeSpanString(duration);
  }

  private static void appendTestSummary(StringBuffer message, Run<?, ?> run) {
    AbstractTestResultAction<?> action = run.getAction(AbstractTestResultAction.class);
    if (action != null) {
      int total = action.getTotalCount();
      int failed = action.getFailCount();
      int skipped = action.getSkipCount();
      message.append("\nTest Status:\n");
      message.append("\tPassed: ").append(total - failed - skipped);
      message.append(", Failed: ").append(failed);
      message.append(", Skipped: ").append(skipped);
    } else {
      message.append("\nNo Tests found.");
    }
  }
}
