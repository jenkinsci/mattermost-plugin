package jenkins.plugins.mattermost;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import jenkins.model.Jenkins;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies that a self-signed HTTPS endpoint is only accepted when the global "trust all
 * certificates" option is enabled.
 */
public class MattermostSslTest {

	@Rule
	public JenkinsRule jenkinsRule = new JenkinsRule();

	@After
	public void resetTrustAllCertificates() {
		MattermostNotifier.DescriptorImpl descriptor =
				Jenkins.get().getDescriptorByType(MattermostNotifier.DescriptorImpl.class);
		if (descriptor != null) {
			descriptor.setTrustAllCertificates(false);
		}
	}

	@Test
	public void publishToSelfSignedEndpointRequiresTrustAllCertificates() throws Exception {
		try (SelfSignedHttpsServer server = new SelfSignedHttpsServer()) {
			StandardMattermostService service =
					new StandardMattermostService(server.endpoint(), "#room", "");

			assertFalse("self-signed certificate must be rejected by default", service.publish("message"));

			Jenkins.get()
					.getDescriptorByType(MattermostNotifier.DescriptorImpl.class)
					.setTrustAllCertificates(true);

			assertTrue("self-signed certificate must be accepted when trust-all is enabled",
					service.publish("message"));
		}
	}

	/** Minimal HTTPS server with a certificate that is generated at runtime. */
	private static final class SelfSignedHttpsServer implements AutoCloseable {
		private final Path keystoreDirectory;
		private final Path keystore;
		private final HttpsServer server;

		private SelfSignedHttpsServer() throws Exception {
			keystoreDirectory = Files.createTempDirectory("mattermost-ssl-test");
			keystore = keystoreDirectory.resolve("keystore.p12");
			generateKeystore(keystore);
			server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
			server.setHttpsConfigurator(new HttpsConfigurator(createServerSslContext(keystore)));
			server.createContext("/", exchange -> {
				try (exchange) {
					exchange.getRequestBody().readAllBytes();
					byte[] response = "OK".getBytes(StandardCharsets.UTF_8);
					exchange.sendResponseHeaders(200, response.length);
					try (OutputStream body = exchange.getResponseBody()) {
						body.write(response);
					}
				}
			});
			server.start();
		}

		private String endpoint() {
			return "https://localhost:" + server.getAddress().getPort() + "/";
		}

		@Override
		public void close() throws Exception {
			server.stop(0);
			Files.deleteIfExists(keystore);
			Files.deleteIfExists(keystoreDirectory);
		}
	}

	private static void generateKeystore(Path keystore) throws Exception {
		File keytool = new File(new File(System.getProperty("java.home"), "bin"), "keytool");
		Process process = new ProcessBuilder(
				keytool.getAbsolutePath(),
				"-genkeypair",
				"-alias", "test",
				"-keyalg", "RSA",
				"-keysize", "2048",
				"-validity", "2",
				"-dname", "CN=localhost",
				"-ext", "SAN=dns:localhost,ip:127.0.0.1",
				"-storetype", "PKCS12",
				"-storepass", "changeit",
				"-keypass", "changeit",
				"-noprompt",
				"-keystore", keystore.toString())
				.redirectErrorStream(true)
				.start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exitCode = process.waitFor();
		assertEquals("keytool failed: " + output, 0, exitCode);
	}

	private static SSLContext createServerSslContext(Path keystore) throws Exception {
		char[] password = "changeit".toCharArray();
		KeyStore keyStore = KeyStore.getInstance("PKCS12");
		try (InputStream in = Files.newInputStream(keystore)) {
			keyStore.load(in, password);
		}
		KeyManagerFactory keyManagerFactory =
				KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		keyManagerFactory.init(keyStore, password);
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(keyManagerFactory.getKeyManagers(), null, null);
		return context;
	}
}
