# aws-emulator

A Docker image of the [AWS Emulator](https://github.com/aws/aws-emulator) for `linux/amd64` and
`linux/arm64`, and a small Testcontainers library for testing S3, SQS, Secrets Manager and
EventBridge Scheduler code from Java 27+. AWS publishes packages but no image. This
project is unofficial.

## Get the image

Releases are published for both architectures:

```bash
docker pull ghcr.io/ag-libs/aws-emulator:1.0.1324
gh attestation verify oci://ghcr.io/ag-libs/aws-emulator:1.0.1324 --repo ag-libs/aws-emulator
```

The second command checks that the image was built by this repository's release workflow.

To build it yourself and run the tests:

```bash
docker build -t aws-emulator:local .
mvn verify
```

The build checks AWS's signature on the package.

## Release

1. Set `AWS_EMULATOR_VERSION` in the `Dockerfile` to one of AWS's
   [available versions](https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/versions.json)
   and merge it.
2. Tag `main` with that version: `git tag v1.0.1324 && git push origin v1.0.1324`. To publish the
   same emulator version again, for example on a newer base image, add a suffix: `v1.0.1324-2`.

The release workflow runs the tests, publishes the image and creates a GitHub release.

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

To use another image, pass `-Daws.emulator.image=ghcr.io/ag-libs/aws-emulator:1.0.1324`.

## Limits

- State is in memory and cannot be reset without a restart. Use unique resource names per test.
- It does not enforce IAM policies as AWS does. Do not use it to test permissions.
- Its certificate covers `localhost`, `127.0.0.1` and `::1`, so a remote Docker host will not work.
- Telemetry to AWS is on by default in the emulator; this image turns it off.

## Licence

This project is under the [Apache License 2.0](LICENSE). The image contains the unmodified
AWS Emulator, which has its [own licence](https://github.com/aws/aws-emulator/blob/main/LICENSE)
and whose [source](https://github.com/aws/aws-emulator/tags) is tagged by version. The notices for
its third-party components, including the LGPL-3.0
[malachite](https://github.com/mhogrefe/malachite) libraries, are in `/opt/aws-emulator`.
