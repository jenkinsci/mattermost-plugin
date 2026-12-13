package jenkins.plugins.mattermost;

import hudson.model.AbstractBuild;
import hudson.model.AbstractProject;
import hudson.model.Result;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SuppressWarnings({"rawtypes", "unchecked"})
public class ActiveNotifierTest {

  @Test
  public void startedBuildShowsStartedStatus() {
    AbstractBuild build = mock(AbstractBuild.class);
    when(build.getResult()).thenReturn(null);

    assertEquals(
        ":hourglass_flowing_sand: Started",
        ActiveNotifier.MessageBuilder.getStatusMessage(build));
  }

  @Test
  public void successfulBuildShowsSuccessStatus() {
    AbstractBuild build = mockBuild(Result.SUCCESS, Result.SUCCESS, null);

    assertEquals(
        ":white_check_mark: Success",
        ActiveNotifier.MessageBuilder.getStatusMessage(build));
  }

  @Test
  public void failureAfterFailureShowsStillFailingStatus() {
    AbstractBuild build = mockBuild(Result.FAILURE, Result.FAILURE, null);

    assertEquals(
        ":no_entry_sign: Still Failing",
        ActiveNotifier.MessageBuilder.getStatusMessage(build));
  }

  @Test
  public void abortedBuildShowsAbortedStatus() {
    AbstractBuild build = mockBuild(Result.ABORTED, null, null);

    assertEquals(
        ":warning: Aborted",
        ActiveNotifier.MessageBuilder.getStatusMessage(build));
  }

  private AbstractBuild mockBuild(
      Result result, Result previousResult, Result previousSuccessfulResult) {
    AbstractBuild build = mock(AbstractBuild.class);
    AbstractProject project = mock(AbstractProject.class);

    when(build.getResult()).thenReturn(result);
    // getProject() is used by the current implementation, getParent() by the version in #43.
    when(build.getProject()).thenReturn(project);
    when(build.getParent()).thenReturn(project);
    when(build.getPreviousSuccessfulBuild()).thenReturn(null);

    AbstractBuild previousBuild = null;
    if (previousResult != null) {
      previousBuild = mock(AbstractBuild.class);
      when(previousBuild.getResult()).thenReturn(previousResult);
      when(previousBuild.getPreviousBuild()).thenReturn(null);
    }
    AbstractBuild lastBuild = mock(AbstractBuild.class);
    when(lastBuild.getPreviousBuild()).thenReturn(previousBuild);
    when(project.getLastBuild()).thenReturn(lastBuild);

    if (previousSuccessfulResult != null) {
      AbstractBuild previousSuccessfulBuild = mock(AbstractBuild.class);
      when(previousSuccessfulBuild.getResult()).thenReturn(previousSuccessfulResult);
      when(build.getPreviousSuccessfulBuild()).thenReturn(previousSuccessfulBuild);
    }

    return build;
  }
}
