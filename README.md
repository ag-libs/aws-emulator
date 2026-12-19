# aws-emulator

A Docker image of the [AWS Emulator](https://github.com/aws/aws-emulator) for `linux/amd64` and
`linux/arm64`, and a small Testcontainers library for testing S3, SQS, Secrets Manager and
EventBridge Scheduler code from Java 27+. AWS publishes packages but no image. This project is unofficial.

## Build the image

For this machine:

```bash
docker build -t aws-emulator:local .
```

For both architectures, pushed to a registry (no QEMU needed):

```bash
docker buildx create --name multiarch --driver docker-container
docker buildx build --builder multiarch --platform linux/amd64,linux/arm64 \
  -t <registry>/aws-emulator:1.0.1324 --push .
```

The build checks AWS's signature on the package. To upgrade, change `AWS_EMULATOR_VERSION` in both
places in the `Dockerfile`; AWS lists the
[available versions](https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/versions.json).

## Test it

```bash
mvn verify
mvn verify -Daws.emulator.image=<registry>/aws-emulator:1.0.1324
```

## Use it in a project

Run `mvn install` here, then add one dependency:

```xml
<dependency>
  <groupId>io.github.ag-libs.aws-emulator</groupId>
  <artifactId>aws-emulator-testcontainers</artifactId>
  <version>0.1.0-SNAPSHOT</version>
  <scope>test</scope>
</dependency>
```

```java
class OrdersIT {

  static final AwsEmulator AWS = AwsEmulator.shared();

  @Test
  void test() {
    AWS.sqs().createQueue(b -> b.queueName("orders"));
    AWS.s3().createBucket(b -> b.bucket("invoices"));
  }
}
```

The emulator starts on first use and is shared by all test classes in the run. `AWS.secrets()`
returns the Secrets Manager client, `AWS.scheduler()` the EventBridge Scheduler client, `AWS.schedulerRoleArn()` a role its targets can use, and
`AWS.configure(builder)` points any other synchronous SDK client at the emulator. `AwsEmulatorIT` has an example for each service.

To use another image, pass `-Daws.emulator.image=<registry>/aws-emulator:1.0.1324`.

## Limits

- State is in memory and cannot be reset without a restart. Use unique resource names per test.
- It does not enforce IAM policies as AWS does. Do not use it to test permissions.
- Its certificate covers `localhost`, `127.0.0.1` and `::1`, so a remote Docker host will not work.
- Telemetry to AWS is on by default in the emulator; this image turns it off.

## Licence

This project is under the [Apache License 2.0](LICENSE). The AWS Emulator inside the image has its
[own licence](https://github.com/aws/aws-emulator/blob/main/LICENSE).
