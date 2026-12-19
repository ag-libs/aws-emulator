package io.github.aglibs.awsemulator;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.scheduler.model.FlexibleTimeWindowMode;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

class AwsEmulatorIT {

  static final AwsEmulator AWS = AwsEmulator.shared();

  @Test
  void s3StoresAndReturnsObject() {
    final var bucket = unique("bucket");
    AWS.s3().createBucket(b -> b.bucket(bucket));
    AWS.s3().putObject(b -> b.bucket(bucket).key("hello.txt"), RequestBody.fromString("hello"));

    final var object = AWS.s3().getObjectAsBytes(b -> b.bucket(bucket).key("hello.txt"));
    assertEquals("hello", object.asUtf8String());
  }

  @Test
  void sqsDeliversMessage() {
    final var queueUrl = createQueue();
    AWS.sqs().sendMessage(b -> b.queueUrl(queueUrl).messageBody("order-1"));

    assertEquals("order-1", receive(queueUrl));
  }

  @Test
  void secretsReturnsChangedValue() {
    final var name = unique("secret");
    AWS.secrets().createSecret(b -> b.name(name).secretString("first"));
    assertEquals("first", AWS.secrets().getSecretValue(b -> b.secretId(name)).secretString());

    AWS.secrets().putSecretValue(b -> b.secretId(name).secretString("second"));
    assertEquals("second", AWS.secrets().getSecretValue(b -> b.secretId(name)).secretString());
  }

  @Test
  void schedulerSendsMessageToSqs() {
    final var queueUrl = createQueue();
    final var queueArn =
        AWS.sqs()
            .getQueueAttributes(
                b -> b.queueUrl(queueUrl).attributeNames(QueueAttributeName.QUEUE_ARN))
            .attributes()
            .get(QueueAttributeName.QUEUE_ARN);
    final var time =
        LocalDateTime.now(ZoneOffset.UTC).plusSeconds(3).truncatedTo(ChronoUnit.SECONDS);

    AWS.scheduler()
        .createSchedule(
            b ->
                b.name(unique("schedule"))
                    .scheduleExpression("at(" + time + ")")
                    .flexibleTimeWindow(w -> w.mode(FlexibleTimeWindowMode.OFF))
                    .target(
                        t ->
                            t.arn(queueArn)
                                .roleArn(AWS.schedulerRoleArn())
                                .input("run-job")));

    assertEquals("run-job", receive(queueUrl));
  }

  private static String createQueue() {
    return AWS.sqs().createQueue(b -> b.queueName(unique("queue"))).queueUrl();
  }

  private static String receive(String queueUrl) {
    return AWS.sqs()
        .receiveMessage(b -> b.queueUrl(queueUrl).waitTimeSeconds(20))
        .messages()
        .getFirst()
        .body();
  }

  private static String unique(String prefix) {
    return prefix + "-" + UUID.randomUUID();
  }
}
