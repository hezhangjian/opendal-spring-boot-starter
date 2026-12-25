/*
 * Copyright 2026 opendal-contrib authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.opendal.spring.boot.actuator;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.opendal.spring.boot.autoconfigure.OpenDALAutoConfiguration;
import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import java.nio.file.Path;
import java.util.Map;
import org.apache.opendal.Operator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class OpenDALHealthIndicatorAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OpenDALAutoConfiguration.class, OpenDALHealthIndicatorAutoConfiguration.class));

    @Test
    void reportsUpForHealthyMemoryOperator() {
        contextRunner.withPropertyValues("opendal.scheme=memory").run(context -> {
            assertThat(context).hasSingleBean(OpenDALHealthIndicator.class);
            Health health = context.getBean(OpenDALHealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).containsEntry("scheme", "memory");
            assertThat(health.getDetails()).containsEntry("operator", "default");
        });
    }

    @Test
    void reportsUpForHealthyFsOperator(@TempDir Path tempDir) {
        contextRunner
                .withPropertyValues("opendal.scheme=fs", "opendal.options.root=" + tempDir.toAbsolutePath())
                .run(context -> {
                    Health health =
                            context.getBean(OpenDALHealthIndicator.class).health();
                    assertThat(health.getStatus()).isEqualTo(Status.UP);
                    assertThat(health.getDetails()).containsEntry("scheme", "fs");
                });
    }

    @Test
    void aggregatesMultipleOperatorsAndReportsDownWhenOneIsClosed(@TempDir Path tempDir) {
        contextRunner
                .withPropertyValues(
                        "opendal.scheme=memory",
                        "opendal.operators.local.scheme=fs",
                        "opendal.operators.local.options.root=" + tempDir.toAbsolutePath())
                .run(context -> {
                    OpenDALHealthIndicator indicator = context.getBean(OpenDALHealthIndicator.class);
                    Health healthy = indicator.health();
                    assertThat(healthy.getStatus()).isEqualTo(Status.UP);
                    assertThat(healthy.getDetails()).containsKeys("default", "local");

                    // Closing one operator should surface DOWN in aggregated health.
                    OpenDALOperatorRegistry registry = context.getBean(OpenDALOperatorRegistry.class);
                    registry.getOperator("local").close();

                    Health degraded = indicator.health();
                    assertThat(degraded.getStatus()).isEqualTo(Status.DOWN);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> localDetails =
                            (Map<String, Object>) degraded.getDetails().get("local");
                    assertThat(localDetails).containsEntry("status", Status.DOWN.getCode());
                });
    }

    @Test
    void probesConfiguredHealthPath() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.health.path=health/ready")
                .run(context -> {
                    OpenDALHealthIndicator indicator = context.getBean(OpenDALHealthIndicator.class);
                    assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);

                    Operator operator = context.getBean(Operator.class);
                    operator.write("health/ready", "ok");
                    assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
                });
    }

    @Test
    void reportsUnknownWhenNoOperatorsConfigured() {
        contextRunner.run(context -> {
            Health health = context.getBean(OpenDALHealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(Status.UNKNOWN);
        });
    }

    @Test
    void disablesHealthIndicatorWhenManagementPropertyIsFalse() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory", "management.health.opendal.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(OpenDALHealthIndicator.class));
    }

    @Test
    void skipsHealthIndicatorWhenActuatorIsAbsentFromClasspath() {
        contextRunner
                .withClassLoader(new FilteredClassLoader("org.springframework.boot.actuate"))
                .withPropertyValues("opendal.scheme=memory")
                .run(context -> {
                    assertThat(context).hasSingleBean(Operator.class);
                    assertThat(context).doesNotHaveBean("opendalHealthIndicator");
                });
    }
}
