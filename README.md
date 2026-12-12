# Mattermost plugin for Jenkins

This plugin allows users to send build notifications to a self-hosted
[Mattermost](http://www.mattermost.org/) installation.

It is based on a fork of the Slack plugin:
https://github.com/jenkinsci/slack-plugin/

The Slack plugin was a fork of the HipChat plugin:
https://github.com/jlewallen/jenkins-hipchat-plugin

Which in turn, was a fork of the Campfire plugin.

It includes [Jenkins Pipeline](https://github.com/jenkinsci/workflow-plugin) support as of version 2.0:

```
mattermostSend color: 'good', message: 'Message from Jenkins Pipeline', text: 'optional for @here mentions and searchable text'
```

To post a message as a reply in an existing thread, pass the id of the root post:

```
mattermostSend color: 'good', message: 'Build finished', rootId: '8w7k3p4b7j8q9m6d5n2a1c3e'
```

Threading is sent as the `root_id` field of the incoming webhook payload and
requires Mattermost 11.8 or newer. Incoming webhooks do not return post ids, so
the root post id has to be known in advance (for example from a bot post).

# Resolving a Mattermost user id from an email address

Git commit metadata contains email addresses, while the Mattermost API expects user ids. The
`mattermostUserIdFromEmail` step looks up the user id through the Mattermost REST API:

```groovy
pipeline {
    agent any
    stages {
        stage('Notify commit author') {
            steps {
                script {
                    def email = sh(script: 'git log -1 --pretty=%ae', returnStdout: true).trim()
                    def userId = mattermostUserIdFromEmail(email: email)
                    echo "Last commit author is Mattermost user ${userId}"
                }
            }
        }
    }
}
```

The step fails the build when Mattermost does not know the email address, or when the API is not
configured. Use the returned id wherever the Mattermost API expects a user id, for example when
opening a direct message channel. Configure the API URL and an API token in *Manage Jenkins >
System > Global Mattermost Notifier Settings > Mattermost API (optional)*. The token must be a bot
or personal access token with permission to read users; Jenkins stores it encrypted and never logs
it. The base URL is the Mattermost server URL, e.g. `https://mattermost.example.com`, without
`/api/v4`.

The post-build action also supports an optional custom message per build result
(success, failure, unstable, aborted and not built). A per-result message takes
precedence over the generic custom message when it is set. Environment variables
and token macros are expanded in both kinds of messages.

The `mattermostNotify` step sends the predefined notification for the current build, the same
message the Freestyle post-build step sends: job and build name, build status, duration and a
link to the build. The attachment color follows the build result.

```
mattermostNotify channel: '#jenkins', includeTestSummary: true, customMessage: 'Built on ${NODE_NAME}'
```

`customMessage` is appended on its own line, and environment variables in it are expanded.
Token Macro is not expanded.

# Jenkins Instructions

Requires Jenkins 2.555.3 or newer running on Java 21 or newer.

1. The first step is to set up a Mattermost server
2. Then Configure an incoming webhook
3. Install this plugin on your Jenkins server
4. **Add it as a Post-build action** in your Jenkins job.

# Developer instructions

## Nix environment

Use a recent Nixpkgs channel that provides `jdk21`. Enter the development shell:

```sh
nix-shell
```

The shell provides the full JDK 21, Maven, Git, and fonts for the browser-based
Jenkins tests. It sets `JAVA_HOME` automatically.

To run the tests and package the plugin without entering an interactive shell:

```sh
nix-shell --run 'mvn clean package'
```

With [direnv](https://direnv.net/) installed and hooked into your shell, run
`direnv allow` once in this directory. The `.envrc` file then loads `shell.nix`
automatically when you enter the project.

## Manual environment

Make sure you have Maven 3.9.6 or newer and a full JDK 21 installed, including
font support for the browser-based Jenkins tests.
Set `JAVA_HOME` to your JDK 21 installation before running Maven:

```sh
export JAVA_HOME=/path/to/jdk21
```

## Development commands

Start a local Jenkins instance with the plugin:

    mvn hpi:run

Run unit tests

    mvn test

Run SpotBugs:

    mvn spotbugs:check

Create an HPI file to install in Jenkins (HPI file will be in `target/mattermost.hpi`).

    mvn package

## End-to-end tests

The end-to-end tests run real Jenkins jobs against a real Mattermost server.
[Docker](https://docs.docker.com/get-docker/) must be running; the test starts
Mattermost 12.2 and Postgres 15 in containers via Testcontainers, provisions a
team, a channel and an incoming webhook, and then verifies the posts through the
Mattermost REST API.

They are skipped by default. Enable them explicitly:

```sh
mvn test -Dtest='*E2ETest' -Dmattermost.e2e=true
```

`MATTERMOST_E2E=true` in the environment works as well. Expect the first run to
take a few minutes, mostly pulling the Mattermost image.
