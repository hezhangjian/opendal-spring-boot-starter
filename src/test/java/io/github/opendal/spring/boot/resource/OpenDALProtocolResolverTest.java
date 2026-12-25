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

package io.github.opendal.spring.boot.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.opendal.spring.boot.autoconfigure.OpenDALAutoConfiguration;
import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.apache.opendal.Operator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.WritableResource;

class OpenDALProtocolResolverTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(OpenDALAutoConfiguration.class));

    @Test
    void injectsDefaultAndNamedResourcesViaValueAndResourceLoader(@TempDir Path tempDir) throws Exception {
        Files.createDirectories(tempDir.resolve("notes"));
        Files.writeString(tempDir.resolve("notes/readme.txt"), "from fs archive");

        contextRunner
                .withPropertyValues(
                        "opendal.scheme=memory",
                        "opendal.operators.archive.scheme=fs",
                        "opendal.operators.archive.options.root=" + tempDir.toAbsolutePath())
                .withUserConfiguration(ResourceConsumerConfig.class)
                .run(context -> {
                    ResourceConsumer consumer = context.getBean(ResourceConsumer.class);

                    assertThat(consumer.defaultResource).isInstanceOf(OpenDALResource.class);
                    assertThat(consumer.archiveResource).isInstanceOf(OpenDALResource.class);

                    // Write via WritableResource to default memory backend and read back via Operator.
                    WritableResource writable = (WritableResource) consumer.defaultResource;
                    try (OutputStream out = writable.getOutputStream()) {
                        out.write("hello value injection".getBytes(StandardCharsets.UTF_8));
                    }
                    Operator defaultOp = context.getBean(Operator.class);
                    assertThat(new String(defaultOp.read("greetings/hello.txt"), StandardCharsets.UTF_8))
                            .isEqualTo("hello value injection");

                    // Read pre-populated file from named fs backend via @Value.
                    assertThat(consumer.archiveResource.exists()).isTrue();
                    assertThat(consumer.archiveResource.getContentAsString(StandardCharsets.UTF_8))
                            .isEqualTo("from fs archive");

                    // Resolve via ResourceLoader directly.
                    Resource dynamic = context.getResource("opendal+archive://notes/new-file.txt");
                    assertThat(dynamic).isInstanceOf(OpenDALResource.class);
                    try (OutputStream out = ((WritableResource) dynamic).getOutputStream()) {
                        out.write("written via loader".getBytes(StandardCharsets.UTF_8));
                    }
                    assertThat(Files.readString(tempDir.resolve("notes/new-file.txt")))
                            .isEqualTo("written via loader");

                    // Non-OpenDAL protocols remain unaffected.
                    Resource classpathResource = context.getResource(
                            "classpath:META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports");
                    assertThat(classpathResource).isNotInstanceOf(OpenDALResource.class);
                    assertThat(classpathResource.exists()).isTrue();
                });
    }

    @Test
    void worksWithUserDefinedOperatorBeanWithoutProperties() {
        contextRunner.withUserConfiguration(CustomOperatorOnlyConfig.class).run(context -> {
            Resource resource = context.getResource("opendal://seeded.txt");
            assertThat(resource).isInstanceOf(OpenDALResource.class);
            assertThat(resource.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("seeded-data");
        });
    }

    @Test
    void throwsClearExceptionsForMissingDefaultOrUnknownNamedOperator() {
        contextRunner.run(context -> {
            assertThatThrownBy(() -> context.getResource("opendal://file.txt"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("No default OpenDAL Operator");
        });

        contextRunner.withPropertyValues("opendal.scheme=memory").run(context -> {
            assertThatThrownBy(() -> context.getResource("opendal+unknown://file.txt"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("unknown");
        });
    }

    @Test
    void resolvesDefaultOperatorByExplicitName() {
        contextRunner
                .withPropertyValues("opendal.default-operator=primary", "opendal.operators.primary.scheme=memory")
                .run(context -> {
                    OpenDALOperatorRegistry registry = context.getBean(OpenDALOperatorRegistry.class);
                    registry.getOperator("primary").write("item.txt", "ok");

                    assertThat(context.getResource("opendal://item.txt").getContentAsString(StandardCharsets.UTF_8))
                            .isEqualTo("ok");
                    assertThat(context.getResource("opendal+primary://item.txt")
                                    .getContentAsString(StandardCharsets.UTF_8))
                            .isEqualTo("ok");
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class ResourceConsumerConfig {

        @Bean
        ResourceConsumer resourceConsumer(
                @Value("opendal://greetings/hello.txt") Resource defaultResource,
                @Value("opendal+archive://notes/readme.txt") Resource archiveResource) {
            return new ResourceConsumer(defaultResource, archiveResource);
        }
    }

    static class ResourceConsumer {
        final Resource defaultResource;
        final Resource archiveResource;

        ResourceConsumer(Resource defaultResource, Resource archiveResource) {
            this.defaultResource = defaultResource;
            this.archiveResource = archiveResource;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomOperatorOnlyConfig {

        @Bean(destroyMethod = "close")
        Operator customOperator() {
            Operator operator = Operator.of("memory", Map.of());
            operator.write("seeded.txt", "seeded-data");
            return operator;
        }
    }
}
