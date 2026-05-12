/*
 * Copyright 2026 Aiven Oy and http-connector-for-apache-kafka project contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.aiven.kafka.connect.http;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;

import com.github.dockerjava.api.command.InspectContainerResponse;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.wait.strategy.AbstractWaitStrategy;
import org.testcontainers.containers.wait.strategy.WaitStrategy;

/**
 * Marks the broker ready when {@link AdminClient} can read the cluster id from the mapped PLAINTEXT port
 * ({@link KafkaContainer#KAFKA_PORT} for the legacy {@link KafkaContainer} Confluent image wiring).
 *
 * <p>Confluent {@code cp-kafka} 8.x expects KRaft ({@link KafkaContainer#withKraft()}); ZooKeeper-based startup is
 * not available in these images. Testcontainers' default {@code LogMessageWaitStrategy} regexes still drift across
 * releases; probing the client API avoids that.
 *
 * <p>If the container process exits (for example invalid broker configuration), the wait fails immediately with
 * exit code and a tail of container logs instead of waiting for the full startup timeout.
 */
final class KafkaAdminProbeWaitStrategy extends AbstractWaitStrategy {

    private final int containerBrokerPort;

    KafkaAdminProbeWaitStrategy(final int containerBrokerPort) {
        this.containerBrokerPort = containerBrokerPort;
    }

    static WaitStrategy kafkaBrokerReady() {
        return new KafkaAdminProbeWaitStrategy(KafkaContainer.KAFKA_PORT)
            .withStartupTimeout(Duration.ofMinutes(2));
    }

    @Override
    protected void waitUntilReady() {
        final String host = waitStrategyTarget.getHost();
        final int mappedPort = waitStrategyTarget.getMappedPort(containerBrokerPort);
        final String bootstrap = host + ":" + mappedPort;

        final Map<String, Object> props = new HashMap<>();
        props.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        props.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 3_000);
        props.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 3_000);

        final long deadlineNanos = System.nanoTime() + startupTimeout.toNanos();
        while (System.nanoTime() < deadlineNanos) {
            throwIfKafkaContainerExited(bootstrap);
            try (AdminClient admin = AdminClient.create(props)) {
                admin.describeCluster().clusterId().get(3L, TimeUnit.SECONDS);
                return;
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            } catch (final ExecutionException | RuntimeException | TimeoutException e) {
                throwIfKafkaContainerExited(bootstrap);
                sleepQuietly(500L);
            }
        }
        if (!waitStrategyTarget.isRunning()) {
            throw kafkaContainerExitedIllegalState(bootstrap);
        }
        throw new IllegalStateException(
            "Kafka broker did not become reachable at " + bootstrap + " within " + startupTimeout
        );
    }

    private void throwIfKafkaContainerExited(final String bootstrap) {
        if (!waitStrategyTarget.isRunning()) {
            throw kafkaContainerExitedIllegalState(bootstrap);
        }
    }

    private IllegalStateException kafkaContainerExitedIllegalState(final String bootstrap) {
        final StringBuilder message = new StringBuilder("Kafka container exited before the broker became ready");
        message.append(" (bootstrap=").append(bootstrap).append(").");
        final InspectContainerResponse info = safeCurrentContainerInfo();
        if (info != null && info.getState() != null) {
            final Long exitCode = info.getState().getExitCodeLong();
            if (exitCode != null) {
                message.append(" Exit code: ").append(exitCode).append('.');
            }
        }
        message.append("\n--- container log tail ---\n");
        message.append(tail(safeContainerLogs(), 8_000));
        return new IllegalStateException(message.toString());
    }

    private InspectContainerResponse safeCurrentContainerInfo() {
        try {
            return waitStrategyTarget.getCurrentContainerInfo();
        } catch (final RuntimeException e) {
            return null;
        }
    }

    private String safeContainerLogs() {
        try {
            return Objects.toString(waitStrategyTarget.getLogs(), "");
        } catch (final RuntimeException e) {
            return "(could not read container logs: " + e.getMessage() + ")";
        }
    }

    private static String tail(final String s, final int maxChars) {
        if (s == null || s.isEmpty()) {
            return "(no log output)";
        }
        if (s.length() <= maxChars) {
            return s;
        }
        return "...(truncated, showing last " + maxChars + " characters)\n" + s.substring(s.length() - maxChars);
    }

    private static void sleepQuietly(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
