package com.tixora.backend;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

final class IntegrationServices {
    private IntegrationServices() {}

    static void docker(String action, String environmentVariable, String prefix) throws IOException, InterruptedException {
        String name = System.getenv(environmentVariable);
        assertThat(name).matches(prefix + "[a-f0-9]{12}");
        var process = new ProcessBuilder("docker", action, name)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            fail("Docker %s timed out for the isolated test service".formatted(action));
        }
        assertThat(process.exitValue()).as("Docker %s on isolated %s service", action, prefix).isZero();
    }

    static void eventually(Duration timeout, Runnable assertion) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError | RuntimeException failure) {
                if (System.nanoTime() >= deadline) throw failure;
                Thread.sleep(100);
            }
        }
    }
}
