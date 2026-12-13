package jenkins.plugins.mattermost.workflow;

import hudson.Util;
import hudson.model.Job;
import hudson.model.Result;
import hudson.model.Run;
import hudson.tasks.test.AbstractTestResultAction;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
public class PredefinedMessageTest {

  private static final String BUILD_SERVER_URL = "https://jenkins.example.com/";
  private static final long DURATION = 5000L;

  private final Job job = mock(Job.class);
  private final Run run = mock(Run.class);

  @Before
  public void setUp() {
    when(run.getParent()).thenReturn(job);
    when(run.getUrl()).thenReturn("job/example/42/");
    when(run.getDisplayName()).thenReturn("#42");
    when(run.getDuration()).thenReturn(DURATION);
    when(job.getFullDisplayName()).thenReturn("example");
    when(job.getLastBuild()).thenReturn(run);
    when(run.getPreviousBuild()).thenReturn(null);
    when(run.getPreviousSuccessfulBuild()).thenReturn(null);
  }

  @Test
  public void testSuccessMessage() {
    when(run.getResult()).thenReturn(Result.SUCCESS);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, null);

    assertEquals(
        "example - #42 :white_check_mark: Success after "
            + Util.getTimeSpanString(DURATION)
            + " [Open](https://jenkins.example.com/job/example/42/)",
        message);
  }

  @Test
  public void testFailureMessage() {
    when(run.getResult()).thenReturn(Result.FAILURE);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, null);

    assertEquals(
        "example - #42 :no_entry_sign: Failure after "
            + Util.getTimeSpanString(DURATION)
            + " [Open](https://jenkins.example.com/job/example/42/)",
        message);
  }

  @Test
  public void testStillFailingMessage() {
    Run previousBuild = mock(Run.class);
    when(previousBuild.getResult()).thenReturn(Result.FAILURE);
    when(run.getPreviousBuild()).thenReturn(previousBuild);
    when(run.getResult()).thenReturn(Result.FAILURE);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, null);

    assertTrue(message, message.contains(":no_entry_sign: Still Failing after "));
  }

  @Test
  public void testEscapesJobAndBuildDisplayName() {
    when(run.getResult()).thenReturn(Result.SUCCESS);
    when(job.getFullDisplayName()).thenReturn("folder/job_name");
    when(run.getDisplayName()).thenReturn("#42 *test*");

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, null);

    assertTrue(message, message.startsWith("folder/job\\_name - #42 \\*test\\* "));
  }

  @Test
  public void testNoTestSummaryByDefault() {
    when(run.getResult()).thenReturn(Result.SUCCESS);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, null);

    assertFalse(message, message.contains("Test Status"));
    assertFalse(message, message.contains("No Tests found."));
  }

  @Test
  public void testTestSummary() {
    when(run.getResult()).thenReturn(Result.SUCCESS);
    AbstractTestResultAction action = mock(AbstractTestResultAction.class);
    when(action.getTotalCount()).thenReturn(8);
    when(action.getFailCount()).thenReturn(1);
    when(action.getSkipCount()).thenReturn(2);
    when(run.getAction(AbstractTestResultAction.class)).thenReturn(action);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, true, null);

    assertTrue(message, message.contains("\nTest Status:\n\tPassed: 5, Failed: 1, Skipped: 2"));
  }

  @Test
  public void testNoTestsFound() {
    when(run.getResult()).thenReturn(Result.SUCCESS);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, true, null);

    assertTrue(message, message.contains("\nNo Tests found."));
  }

  @Test
  public void testCustomMessageOnItsOwnLine() {
    when(run.getResult()).thenReturn(Result.SUCCESS);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, "custom message");

    assertTrue(message, message.endsWith(")\ncustom message"));
  }

  @Test
  public void testEmptyCustomMessage() {
    when(run.getResult()).thenReturn(Result.SUCCESS);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, "");

    assertTrue(message, message.endsWith(")"));
  }

  @Test
  public void testRunningBuildUsesElapsedTime() {
    when(run.getResult()).thenReturn(Result.SUCCESS);
    when(run.getDuration()).thenReturn(0L);
    when(run.getStartTimeInMillis()).thenReturn(System.currentTimeMillis() - 120000L);

    String message = PredefinedMessage.createMessage(run, BUILD_SERVER_URL, false, null);

    assertTrue(message, message.contains(" after "));
    assertTrue(message, message.contains("[Open](https://jenkins.example.com/job/example/42/)"));
  }
}
