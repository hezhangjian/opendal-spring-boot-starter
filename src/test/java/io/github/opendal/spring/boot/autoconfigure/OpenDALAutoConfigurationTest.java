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

package io.github.opendal.spring.boot.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.opendal.spring.boot.resource.OpenDALProtocolResolver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.opendal.AsyncExecutor;
import org.apache.opendal.AsyncOperator;
import org.apache.opendal.Metadata;
import org.apache.opendal.Operator;
import org.apache.opendal.layer.LoggingLayer;
import org.apache.opendal.layer.MimeGuessLayer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

class OpenDALAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(OpenDALAutoConfiguration.class));

    @Test
    void doesNotCreateDefaultOperatorsWhenUnconfigured() {
        contextRunner.run(context -> {
            assertThat(context).doesNotHaveBean(Operator.class);
            assertThat(context).doesNotHaveBean(AsyncOperator.class);
            assertThat(context).doesNotHaveBean(AsyncExecutor.class);
            assertThat(context).hasSingleBean(OpenDALOperatorRegistry.class);
            assertThat(context).hasSingleBean(OpenDALProtocolResolver.class);

            OpenDALOperatorRegistry registry = context.getBean(OpenDALOperatorRegistry.class);
            assertThat(registry.findDefaultOperator()).isEmpty();
            assertThat(registry.getOperators()).isEmpty();
        });
    }

    @Test
    void disablesAutoConfigurationWhenPropertyIsFalse() {
        contextRunner
                .withPropertyValues("opendal.enabled=false", "opendal.scheme=memory")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(Operator.class);
                    assertThat(context).doesNotHaveBean(AsyncOperator.class);
                    assertThat(context).doesNotHaveBean(OpenDALOperatorRegistry.class);
                    assertThat(context).doesNotHaveBean(OpenDALProtocolResolver.class);
                });
    }

    @Test
    void createsDefaultMemoryOperatorAndDisposesOnContextClose() {
        AtomicReference<Operator> operatorRef = new AtomicReference<>();
        AtomicReference<AsyncOperator> asyncOperatorRef = new AtomicReference<>();

        contextRunner.withPropertyValues("opendal.scheme=memory").run(context -> {
            assertThat(context).hasSingleBean(Operator.class);
            assertThat(context).hasSingleBean(AsyncOperator.class);

            Operator operator = context.getBean(Operator.class);
            AsyncOperator asyncOperator = context.getBean(AsyncOperator.class);
            operatorRef.set(operator);
            asyncOperatorRef.set(asyncOperator);

            operator.write("hello.txt", "hello opendal");
            assertThat(new String(operator.read("hello.txt"), StandardCharsets.UTF_8))
                    .isEqualTo("hello opendal");
            assertThat(new String(asyncOperator.read("hello.txt").join(), StandardCharsets.UTF_8))
                    .isEqualTo("hello opendal");
        });

        assertThat(operatorRef.get().isDisposed()).isTrue();
        assertThat(asyncOperatorRef.get().isDisposed()).isTrue();
    }

    @Test
    void createsFsOperatorWithOptions(@TempDir Path tempDir) {
        contextRunner
                .withPropertyValues("opendal.scheme=fs", "opendal.options.root=" + tempDir.toAbsolutePath())
                .run(context -> {
                    Operator operator = context.getBean(Operator.class);
                    operator.write("nested/sample.txt", "persisted");
                    assertThat(Files.readString(tempDir.resolve("nested/sample.txt")))
                            .isEqualTo("persisted");
                });
    }

    @Test
    void appliesBuiltInLayersFromProperties() {
        contextRunner
                .withPropertyValues(
                        "opendal.scheme=memory",
                        "opendal.layers.mime-guess.enabled=true",
                        "opendal.layers.timeout.enabled=true",
                        "opendal.layers.timeout.timeout=30s",
                        "opendal.layers.timeout.io-timeout=5s",
                        "opendal.layers.timeout.operation-timeouts.read=15s",
                        "opendal.layers.retry.enabled=true",
                        "opendal.layers.retry.jitter=true",
                        "opendal.layers.retry.factor=1.5",
                        "opendal.layers.retry.min-delay=10ms",
                        "opendal.layers.retry.max-delay=100ms",
                        "opendal.layers.retry.max-times=2",
                        "opendal.layers.concurrent-limit.enabled=true",
                        "opendal.layers.concurrent-limit.permits=16",
                        "opendal.layers.concurrent-limit.read-permits=8",
                        "opendal.layers.concurrent-limit.write-permits=4",
                        "opendal.layers.concurrent-limit.list-permits=4",
                        "opendal.layers.concurrent-limit.http-permits=8",
                        "opendal.layers.throttle.enabled=true",
                        "opendal.layers.throttle.bandwidth=1048576",
                        "opendal.layers.throttle.burst=1048576",
                        "opendal.layers.logging.enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Operator operator = context.getBean(Operator.class);
                    operator.write("config/app.json", "{\"ok\":true}");

                    Metadata metadata = operator.stat("config/app.json");
                    assertThat(metadata.getContentType()).isEqualTo("application/json");
                });
    }

    @Test
    void failsFastWhenThrottleLayerMissingRequiredSettings() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.layers.throttle.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void appliesOrderedCustomizersAndClosesReplacedAsyncOperator() {
        List<String> order = new ArrayList<>();
        AtomicReference<AsyncOperator> replacedHandle = new AtomicReference<>();

        contextRunner
                .withPropertyValues("opendal.scheme=memory")
                .withUserConfiguration(CustomizerConfig.class)
                .withBean("recordingOrderList", List.class, () -> order)
                .withBean("replacedHandleRef", AtomicReference.class, () -> replacedHandle)
                .run(context -> {
                    assertThat(order).containsExactly("first:default", "second:default");
                    assertThat(replacedHandle.get()).isNotNull();
                    assertThat(replacedHandle.get().isDisposed()).isTrue();

                    Operator operator = context.getBean(Operator.class);
                    operator.write("doc.json", "{}");
                    assertThat(operator.stat("doc.json").getContentType()).isEqualTo("application/json");
                });
    }

    @Test
    void closesNativeHandleWhenCustomizerThrowsOrReturnsNull() {
        AtomicReference<AsyncOperator> capturedOnThrow = new AtomicReference<>();
        OpenDALOperatorFactory throwingFactory = new OpenDALOperatorFactory(null, List.of((name, op) -> {
            capturedOnThrow.set(op);
            throw new IllegalStateException("boom");
        }));
        OpenDALProperties.OperatorProperties props = new OpenDALProperties.OperatorProperties();
        props.setScheme("memory");

        assertThatThrownBy(() -> throwingFactory.createAsyncOperator("test", props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");
        assertThat(capturedOnThrow.get().isDisposed()).isTrue();

        AtomicReference<AsyncOperator> capturedOnNull = new AtomicReference<>();
        OpenDALOperatorFactory nullFactory = new OpenDALOperatorFactory(null, List.of((name, op) -> {
            capturedOnNull.set(op);
            return null;
        }));
        assertThatThrownBy(() -> nullFactory.createAsyncOperator("test", props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("returned null");
        assertThat(capturedOnNull.get().isDisposed()).isTrue();
    }

    @Test
    void createsDedicatedAsyncExecutorWithProperDependentBeanEdgesAndDisposesAll() {
        AtomicReference<AsyncExecutor> executorRef = new AtomicReference<>();
        AtomicReference<AsyncOperator> asyncRef = new AtomicReference<>();
        AtomicReference<Operator> operatorRef = new AtomicReference<>();

        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.executor.threads=2")
                .run(context -> {
                    assertThat(context).hasSingleBean(AsyncExecutor.class);
                    executorRef.set(context.getBean(AsyncExecutor.class));
                    asyncRef.set(context.getBean(AsyncOperator.class));
                    operatorRef.set(context.getBean(Operator.class));

                    // Verify Spring recorded destruction dependency edges so operators and registry
                    // are destroyed before AsyncExecutor.
                    ConfigurableListableBeanFactory bf = context.getBeanFactory();
                    assertThat(bf.getDependentBeans("opendalAsyncExecutor")).contains("opendalOperatorFactory");
                    assertThat(bf.getDependentBeans("opendalOperator")).contains("opendalOperatorRegistry");
                    assertThat(bf.getDependentBeans("opendalAsyncOperator"))
                            .contains("opendalOperator", "opendalOperatorRegistry");

                    asyncRef.get().write("exec.txt", "tokio").join();
                    assertThat(new String(operatorRef.get().read("exec.txt"), StandardCharsets.UTF_8))
                            .isEqualTo("tokio");
                });

        assertThat(operatorRef.get().isDisposed()).isTrue();
        assertThat(asyncRef.get().isDisposed()).isTrue();
        assertThat(executorRef.get().isDisposed()).isTrue();
    }

    @Test
    void ignoresBlankExecutorThreadsAndRejectsNonPositiveValues() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.executor.threads=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncExecutor.class);
                });

        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.executor.threads=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void backsOffBothDefaultBeansWhenUserDefinesCustomOperatorBean() {
        AtomicReference<Operator> customRef = new AtomicReference<>();

        contextRunner
                .withPropertyValues("opendal.scheme=memory")
                .withUserConfiguration(CustomOperatorConfig.class)
                .run(context -> {
                    Operator operator = context.getBean(Operator.class);
                    customRef.set(operator);
                    assertThat(context).doesNotHaveBean(AsyncOperator.class);
                    assertThat(operator.read("marker.txt")).isEqualTo("from-user".getBytes(StandardCharsets.UTF_8));
                    OpenDALOperatorRegistry registry = context.getBean(OpenDALOperatorRegistry.class);
                    assertThat(registry.getDefaultOperator()).isSameAs(operator);
                });

        assertThat(customRef.get().isDisposed()).isTrue();
    }

    @Test
    void derivesOperatorFromUserCustomAsyncOperatorBean() {
        contextRunner.withUserConfiguration(CustomAsyncOperatorConfig.class).run(context -> {
            assertThat(context).hasSingleBean(AsyncOperator.class);
            assertThat(context).hasSingleBean(Operator.class);

            Operator operator = context.getBean(Operator.class);
            assertThat(new String(operator.read("async-marker.txt"), StandardCharsets.UTF_8))
                    .isEqualTo("from-custom-async");
        });
    }

    @Test
    void supportsMultipleNamedOperatorsAndDefaultOperatorSelection(@TempDir Path tempDir) {
        AtomicReference<Operator> primaryRef = new AtomicReference<>();
        AtomicReference<Operator> localRef = new AtomicReference<>();
        AtomicReference<AsyncOperator> localAsyncRef = new AtomicReference<>();

        contextRunner
                .withPropertyValues(
                        "opendal.defaultOperator=primary",
                        "opendal.operators.primary.scheme=memory",
                        "opendal.operators.local.scheme=fs",
                        "opendal.operators.local.options.root=" + tempDir.toAbsolutePath())
                .run(context -> {
                    Operator defaultOp = context.getBean(Operator.class);
                    OpenDALOperatorRegistry registry = context.getBean(OpenDALOperatorRegistry.class);

                    assertThat(registry.getNamedOperatorNames()).containsExactly("primary", "local");
                    assertThat(registry.getOperator("primary")).isSameAs(defaultOp);
                    assertThat(registry.getDefaultOperator()).isSameAs(defaultOp);

                    Operator localOp = registry.getOperator("local");
                    AsyncOperator localAsyncOp = registry.getAsyncOperator("local");
                    primaryRef.set(defaultOp);
                    localRef.set(localOp);
                    localAsyncRef.set(localAsyncOp);

                    defaultOp.write("k", "mem-val");
                    localOp.write("disk.txt", "fs-val");

                    assertThat(new String(defaultOp.read("k"), StandardCharsets.UTF_8))
                            .isEqualTo("mem-val");
                    assertThat(Files.readString(tempDir.resolve("disk.txt"))).isEqualTo("fs-val");
                });

        assertThat(primaryRef.get().isDisposed()).isTrue();
        assertThat(localRef.get().isDisposed()).isTrue();
        assertThat(localAsyncRef.get().isDisposed()).isTrue();
    }

    @Test
    void cleansUpAlreadyCreatedNamedOperatorsWhenLaterOperatorFails() {
        AtomicReference<AsyncOperator> firstCreated = new AtomicReference<>();
        OpenDALOperatorFactory factory = new OpenDALOperatorFactory(null, List.of((name, op) -> {
            if ("first".equals(name)) {
                firstCreated.set(op);
            }
            return op;
        }));

        OpenDALProperties props = new OpenDALProperties();
        OpenDALProperties.OperatorProperties firstProps = new OpenDALProperties.OperatorProperties();
        firstProps.setScheme("memory");
        OpenDALProperties.OperatorProperties badProps = new OpenDALProperties.OperatorProperties();
        // Missing scheme triggers failure on second operator.
        props.getOperators().put("first", firstProps);
        props.getOperators().put("second", badProps);

        assertThatThrownBy(() -> new OpenDALOperatorRegistry(props, factory, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("second");
        assertThat(firstCreated.get()).isNotNull();
        assertThat(firstCreated.get().isDisposed()).isTrue();
    }

    @Test
    void rejectsInvalidOperatorNamesAndConflictingConfigurations() {
        contextRunner
                .withPropertyValues(
                        "opendal.scheme=memory",
                        "opendal.default-operator=secondary",
                        "opendal.operators.secondary.scheme=memory")
                .run(context -> assertThat(context).hasFailed());

        contextRunner
                .withPropertyValues("opendal.default-operator=missing", "opendal.operators.present.scheme=memory")
                .run(context -> assertThat(context).hasFailed());

        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.operators.default.scheme=memory")
                .run(context -> assertThat(context).hasFailed());

        contextRunner
                .withPropertyValues("opendal.operators.bad_name.scheme=memory")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomizerConfig {

        @Bean
        @Order(1)
        OpenDALOperatorCustomizer firstCustomizer(
                List<String> recordingOrderList, AtomicReference<AsyncOperator> replacedHandleRef) {
            return (name, operator) -> {
                recordingOrderList.add("first:" + name);
                replacedHandleRef.set(operator);
                return operator.layer(new MimeGuessLayer());
            };
        }

        @Bean
        @Order(2)
        OpenDALOperatorCustomizer secondCustomizer(List<String> recordingOrderList) {
            return (name, operator) -> {
                recordingOrderList.add("second:" + name);
                return operator.layer(new LoggingLayer());
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomOperatorConfig {

        @Bean(destroyMethod = "close")
        Operator customOperator() {
            Operator op = Operator.of("memory", Map.of());
            op.write("marker.txt", "from-user");
            return op;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomAsyncOperatorConfig {

        @Bean(destroyMethod = "close")
        AsyncOperator customAsyncOperator() {
            AsyncOperator op = AsyncOperator.of("memory", Map.of());
            op.write("async-marker.txt", "from-custom-async").join();
            return op;
        }
    }
}
