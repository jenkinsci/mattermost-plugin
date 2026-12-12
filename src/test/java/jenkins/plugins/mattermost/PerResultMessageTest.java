package jenkins.plugins.mattermost;

import hudson.model.BuildListener;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.Result;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;

public class PerResultMessageTest {

  @Rule public JenkinsRule j = new JenkinsRule();

  private static MattermostNotifier newNotifier() {
    return new MattermostNotifier(
        "endpoint",
        "room",
        "icon",
        "https://jenkins.example.com/",
        "sendAs",
        false,
        false,
        false,
        false,
        false,
        false,
        false,
        false,
        false,
        CommitInfoChoice.NONE,
        false,
        "",
        false,
        "");
  }

  private static ActiveNotifier newActiveNotifier(MattermostNotifier notifier) {
    TokenExpander tokenExpander = (template, build) -> template;
    return new ActiveNotifier(notifier, mock(BuildListener.class), tokenExpander);
  }

  @Test
  public void customMessageForResultReturnsConfiguredMessage() {
    MattermostNotifier notifier = newNotifier();
    notifier.setSuccessMessage("success message");
    notifier.setFailureMessage("failure message");
    notifier.setUnstableMessage("unstable message");
    notifier.setAbortedMessage("aborted message");
    notifier.setNotBuiltMessage("not built message");

    assertEquals("success message", notifier.getCustomMessageForResult(Result.SUCCESS));
    assertEquals("failure message", notifier.getCustomMessageForResult(Result.FAILURE));
    assertEquals("unstable message", notifier.getCustomMessageForResult(Result.UNSTABLE));
    assertEquals("aborted message", notifier.getCustomMessageForResult(Result.ABORTED));
    assertEquals("not built message", notifier.getCustomMessageForResult(Result.NOT_BUILT));
  }

  @Test
  public void customMessageForResultIsNullWhenNotConfigured() {
    MattermostNotifier notifier = newNotifier();

    assertNull(notifier.getCustomMessageForResult(Result.SUCCESS));
    assertNull(notifier.getCustomMessageForResult(Result.FAILURE));
    assertNull(notifier.getCustomMessageForResult(Result.UNSTABLE));
    assertNull(notifier.getCustomMessageForResult(Result.ABORTED));
    assertNull(notifier.getCustomMessageForResult(Result.NOT_BUILT));
    assertNull(notifier.getCustomMessageForResult(null));

    notifier.setSuccessMessage("");
    assertNull(notifier.getCustomMessageForResult(Result.SUCCESS));
  }

  @Test
  public void expandedCustomMessageUsesPerResultMessage() throws Exception {
    FreeStyleProject project = j.createFreeStyleProject("per-result");
    FreeStyleBuild build = j.buildAndAssertSuccess(project);

    MattermostNotifier notifier = newNotifier();
    notifier.setIncludeCustomMessage(true);
    notifier.setCustomMessage("generic message");
    notifier.setSuccessMessage("per-result message");

    assertEquals(
        "per-result message", newActiveNotifier(notifier).getExpandedCustomMessage(build));
  }

  @Test
  public void expandedCustomMessageFallsBackToGenericMessage() throws Exception {
    FreeStyleProject project = j.createFreeStyleProject("fallback");
    FreeStyleBuild build = j.buildAndAssertSuccess(project);

    MattermostNotifier notifier = newNotifier();
    notifier.setIncludeCustomMessage(true);
    notifier.setCustomMessage("generic message");

    assertEquals("generic message", newActiveNotifier(notifier).getExpandedCustomMessage(build));
  }

  @Test
  public void expandedCustomMessageIsEmptyWithoutAnyMessage() throws Exception {
    FreeStyleProject project = j.createFreeStyleProject("no-message");
    FreeStyleBuild build = j.buildAndAssertSuccess(project);

    assertEquals("", newActiveNotifier(newNotifier()).getExpandedCustomMessage(build));
  }

  @Test
  public void expandedCustomMessageExpandsEnvironmentVariables() throws Exception {
    FreeStyleProject project = j.createFreeStyleProject("env-expansion");
    FreeStyleBuild build = j.buildAndAssertSuccess(project);

    MattermostNotifier notifier = newNotifier();
    notifier.setSuccessMessage("build $BUILD_NUMBER");

    assertEquals("build 1", newActiveNotifier(notifier).getExpandedCustomMessage(build));
  }

  @Test
  public void expandedCustomMessageExpandsTokens() throws Exception {
    FreeStyleProject project = j.createFreeStyleProject("token-expansion");
    FreeStyleBuild build = j.buildAndAssertSuccess(project);

    MattermostNotifier notifier = newNotifier();
    notifier.setSuccessMessage("build @TOKEN@");

    TokenExpander tokenExpander =
        (template, currentBuild) -> template.replace("@TOKEN@", "expanded");
    ActiveNotifier activeNotifier =
        new ActiveNotifier(notifier, mock(BuildListener.class), tokenExpander);

    assertEquals("build expanded", activeNotifier.getExpandedCustomMessage(build));
  }
}
