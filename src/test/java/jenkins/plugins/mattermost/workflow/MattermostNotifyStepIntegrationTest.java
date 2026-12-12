package jenkins.plugins.mattermost.workflow;

import hudson.model.Result;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.steps.StepConfigTester;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import java.util.concurrent.TimeUnit;

public class MattermostNotifyStepIntegrationTest {
  @Rule
  public JenkinsRule jenkinsRule = new JenkinsRule();

  @Test
  public void configRoundTrip() throws Exception {
    MattermostNotifyStep step1 = new MattermostNotifyStep();
    step1.setChannel("#channel");
    step1.setIcon("icon");
    step1.setEndpoint("teamDomain");
    step1.setCustomMessage("custom ${BUILD_NUMBER}");
    step1.setIncludeTestSummary(true);
    step1.setFailOnError(true);

    MattermostNotifyStep step2 = new StepConfigTester(jenkinsRule).configRoundTrip(step1);
    jenkinsRule.assertEqualDataBoundBeans(step1, step2);
  }

  @Test
  public void testPredefinedNotification() throws Exception {
    WorkflowJob job = jenkinsRule.jenkins.createProject(WorkflowJob.class, "workflow");
    try (TestListener target = TestListener.create("/hooks/obvious-random-token")) {
      job.setDefinition(
          new CpsFlowDefinition(
              "currentBuild.result = 'SUCCESS'\n"
                  + "mattermostNotify channel: '#jenkins', icon: 'icon', includeTestSummary: true, "
                  + "customMessage: 'custom marker ${BUILD_NUMBER} end', "
                  + "endpoint: 'http://localhost:"
                  + target.port
                  + "/hooks/obvious-random-token'",
              true));

      WorkflowRun run = jenkinsRule.assertBuildStatusSuccess(job.scheduleBuild2(0).get());
      String payload = target.messages.poll(10, TimeUnit.SECONDS);
      Assert.assertNotNull(payload);
      Assert.assertTrue(payload, payload.contains(":white_check_mark: Success"));
      Assert.assertTrue(
          payload,
          payload.contains("[Open](" + jenkinsRule.getURL() + run.getUrl() + ")"));
      Assert.assertTrue(
          payload, payload.contains("custom marker " + run.getNumber() + " end"));
      Assert.assertTrue(payload, payload.contains("No Tests found."));
    }
  }

  @Test
  public void testNoCustomMessage() throws Exception {
    WorkflowJob job = jenkinsRule.jenkins.createProject(WorkflowJob.class, "workflow");
    try (TestListener target = TestListener.create("/hooks/obvious-random-token")) {
      job.setDefinition(
          new CpsFlowDefinition(
              "currentBuild.result = 'FAILURE'\n"
                  + "mattermostNotify channel: '#jenkins', icon: 'icon', "
                  + "endpoint: 'http://localhost:"
                  + target.port
                  + "/hooks/obvious-random-token'",
              true));

      WorkflowRun run =
          jenkinsRule.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0).get());
      String payload = target.messages.poll(10, TimeUnit.SECONDS);
      Assert.assertNotNull(payload);
      Assert.assertTrue(payload, payload.contains(":no_entry_sign: Failure"));
      Assert.assertTrue(payload, payload.contains("[Open](" + jenkinsRule.getURL() + run.getUrl() + ")"));
      Assert.assertFalse(payload, payload.contains("Test Status"));
    }
  }
}
