package io.github.aglibs.awsemulator;

import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.model.Capability;
import java.net.URI;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.List;
import java.util.Properties;
import javax.net.ssl.TrustManagerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.awscore.client.builder.AwsSyncClientBuilder;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.iam.IamClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.scheduler.SchedulerClient;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * The AWS Emulator in a container, started once and shared by all tests of a run. Testcontainers
 * removes it when the JVM exits.
 */
public class AwsEmulator extends GenericContainer<AwsEmulator> {

  private static final String IMAGE =
      System.getProperty("aws.emulator.image", "aws-emulator:local");
  private static final int PORT = 9297;
  private static final String FILES = "/home/emulator/.aws/emulator/" + PORT + "/";
  private static final long MEMORY_BYTES = 2L * 1024 * 1024 * 1024;

  private static final String TRUST_SCHEDULER =
      """
      {"Version":"2012-10-17","Statement":[{"Effect":"Allow",
      "Principal":{"Service":"scheduler.amazonaws.com"},"Action":"sts:AssumeRole"}]}
      """;
  private static final String ALLOW_ALL =
      """
      {"Version":"2012-10-17","Statement":[{"Effect":"Allow","Action":"*","Resource":"*"}]}
      """;

  private static AwsEmulator shared;

  private StaticCredentialsProvider credentials;
  private SdkHttpClient httpClient;
  private S3Client s3;
  private SqsClient sqs;
  private SecretsManagerClient secrets;
  private SchedulerClient scheduler;
  private String schedulerRoleArn;

  AwsEmulator() {
    super(DockerImageName.parse(IMAGE));
    withExposedPorts(PORT);
    // AWS recommends this cap: all state is held in memory.
    withCreateContainerCmdModifier(
        cmd ->
            cmd.getHostConfig()
                .withMemory(MEMORY_BYTES)
                .withMemorySwap(MEMORY_BYTES)
                .withCapDrop(Capability.ALL)
                .withSecurityOpts(List.of("no-new-privileges")));
    waitingFor(Wait.forHttps("/__admin/health").allowInsecure());
  }

  /** Returns the shared emulator, starting it on the first call. */
  public static synchronized AwsEmulator shared() {
    if (shared == null) {
      final var emulator = new AwsEmulator();
      emulator.start();
      shared = emulator;
    }
    return shared;
  }

  public S3Client s3() {
    return s3;
  }

  public SqsClient sqs() {
    return sqs;
  }

  public SecretsManagerClient secrets() {
    return secrets;
  }

  public SchedulerClient scheduler() {
    return scheduler;
  }

  /** A role for schedule targets: Scheduler rejects a schedule whose role does not exist. */
  public String schedulerRoleArn() {
    return schedulerRoleArn;
  }

  /** Points any other synchronous AWS SDK client builder at this emulator. */
  public <B extends AwsClientBuilder<B, ?> & AwsSyncClientBuilder<B, ?>> B configure(B builder) {
    // With an IP address the SDK keeps S3 bucket names in the path, as the emulator requires.
    final var host = getHost().equals("localhost") ? "127.0.0.1" : getHost();
    return builder
        .endpointOverride(URI.create("https://" + host + ":" + getMappedPort(PORT)))
        .region(Region.US_EAST_1)
        .credentialsProvider(credentials)
        .httpClient(httpClient);
  }

  // The emulator creates new credentials and a new CA on every start.
  @Override
  protected void containerIsStarted(InspectContainerResponse containerInfo) {
    credentials =
        copyFileFromContainer(
            FILES + "emulator_credentials",
            in -> {
              final var file = new Properties();
              file.load(in);
              return StaticCredentialsProvider.create(
                  AwsBasicCredentials.create(
                      file.getProperty("aws_access_key_id"),
                      file.getProperty("aws_secret_access_key")));
            });
    final var trustManagers =
        copyFileFromContainer(
            FILES + "ca.pem",
            in -> {
              final var keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
              keyStore.load(null, null);
              keyStore.setCertificateEntry(
                  "aws-emulator", CertificateFactory.getInstance("X.509").generateCertificate(in));
              final var factory =
                  TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
              factory.init(keyStore);
              return factory.getTrustManagers();
            });
    httpClient = Apache5HttpClient.builder().tlsTrustManagersProvider(() -> trustManagers).build();
    s3 = configure(S3Client.builder()).build();
    sqs = configure(SqsClient.builder()).build();
    secrets = configure(SecretsManagerClient.builder()).build();
    scheduler = configure(SchedulerClient.builder()).build();
    schedulerRoleArn = createSchedulerRole();
  }

  private String createSchedulerRole() {
    final var name = "scheduler";
    try (var iam = configure(IamClient.builder()).build()) {
      final var role =
          iam.createRole(b -> b.roleName(name).assumeRolePolicyDocument(TRUST_SCHEDULER)).role();
      iam.putRolePolicy(b -> b.roleName(name).policyName("all").policyDocument(ALLOW_ALL));
      return role.arn();
    }
  }
}
