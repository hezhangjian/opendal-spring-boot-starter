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

package io.github.opendal.spring.boot.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import io.github.opendal.spring.boot.autoconfigure.OpenDALAutoConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import org.apache.opendal.Entry;
import org.apache.opendal.ListOptions;
import org.apache.opendal.Metadata;
import org.apache.opendal.OpenDALException;
import org.apache.opendal.Operator;
import org.apache.opendal.ReadOptions;
import org.apache.opendal.WriteOptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

class OpenDALTemplateTest {

    public record UserProfile(String userName, int score, Instant updatedAt) {}

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = EmailEvent.class, name = "email"),
        @JsonSubTypes.Type(value = SmsEvent.class, name = "sms")
    })
    sealed interface NotificationEvent permits EmailEvent, SmsEvent {}

    public record EmailEvent(String address) implements NotificationEvent {}

    public record SmsEvent(String phoneNumber) implements NotificationEvent {}

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, OpenDALAutoConfiguration.class));

    @Test
    void doesNotCreateTemplateWhenNoOperatorConfigured() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(OpenDALSerializerFactory.class);
            assertThat(context).doesNotHaveBean(OpenDALTemplate.class);
        });
    }

    @Test
    void supportsSyncAndAsyncPojoStringAndByteArrayOperations() {
        contextRunner.withPropertyValues("opendal.scheme=memory").run(context -> {
            OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
            Operator operator = context.getBean(Operator.class);

            // Structured record round-trip (including JavaTime Instant via Spring Boot's ObjectMapper)
            OpenDALOperations<UserProfile> profileOps = template.ops(UserProfile.class);
            assertThat(template.ops(UserProfile.class)).isSameAs(profileOps);

            UserProfile alice = new UserProfile("Alice", 42, Instant.parse("2026-12-28T06:00:00Z"));
            assertThat(profileOps.exists("users/alice.json")).isFalse();

            profileOps.write(
                    "users/alice.json",
                    alice,
                    WriteOptions.builder().contentType("application/json").build());
            assertThat(profileOps.exists("users/alice.json")).isTrue();
            assertThat(profileOps.read("users/alice.json")).isEqualTo(alice);

            Metadata stat = profileOps.stat("users/alice.json");
            assertThat(stat.isFile()).isTrue();
            assertThat(stat.getContentLength()).isGreaterThan(0L);

            // Async operations
            UserProfile bob = new UserProfile("Bob", 99, Instant.parse("2026-12-28T07:00:00Z"));
            profileOps.writeAsync("users/bob.json", bob).join();
            assertThat(profileOps.existsAsync("users/bob.json").join()).isTrue();
            assertThat(profileOps.existsAsync("users/missing.json").join()).isFalse();
            assertThat(profileOps.readAsync("users/bob.json").join()).isEqualTo(bob);
            assertThat(profileOps.statAsync("users/bob.json").join().isFile()).isTrue();

            List<Entry> listed = profileOps.list(
                    "users/", ListOptions.builder().recursive(true).build());
            assertThat(listed).extracting(Entry::getPath).contains("users/alice.json", "users/bob.json");
            assertThat(profileOps.listAsync("users/").join())
                    .extracting(Entry::getPath)
                    .contains("users/alice.json", "users/bob.json");

            // Plain String uses UTF-8 without surrounding JSON quotes
            OpenDALOperations<String> stringOps = template.ops(String.class);
            stringOps.write("notes/greeting.txt", "hello opendal");
            assertThat(new String(operator.read("notes/greeting.txt"), StandardCharsets.UTF_8))
                    .isEqualTo("hello opendal");
            assertThat(stringOps.read(
                            "notes/greeting.txt",
                            ReadOptions.builder().offset(6L).length(7L).build()))
                    .isEqualTo("opendal");

            // Raw byte[] pass-through
            OpenDALOperations<byte[]> byteOps = template.ops(byte[].class);
            byte[] raw = new byte[] {1, 2, 3, 4};
            byteOps.writeAsync("raw/bytes.bin", raw).join();
            assertThat(byteOps.read("raw/bytes.bin")).isEqualTo(raw);

            // Delete sync & async
            profileOps.delete("users/alice.json");
            profileOps.deleteAsync("users/bob.json").join();
            assertThat(profileOps.exists("users/alice.json")).isFalse();
            assertThat(profileOps.exists("users/bob.json")).isFalse();
            assertThatThrownBy(() -> profileOps.read("users/alice.json"))
                    .isInstanceOf(OpenDALException.class)
                    .extracting(ex -> ((OpenDALException) ex).getCode())
                    .isEqualTo(OpenDALException.Code.NotFound);
        });
    }

    @Test
    void honorsContextObjectMapperAndSupportsGenericTypeReferences() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory")
                .withUserConfiguration(SnakeCaseJacksonConfig.class)
                .run(context -> {
                    OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
                    Operator operator = context.getBean(Operator.class);
                    ObjectMapper mapper = context.getBean(ObjectMapper.class);

                    UserProfile profile = new UserProfile("Charlie", 7, Instant.EPOCH);
                    template.ops(UserProfile.class).write("users/charlie.json", profile);

                    String storedJson = new String(operator.read("users/charlie.json"), StandardCharsets.UTF_8);
                    assertThat(storedJson).contains("\"user_name\":\"Charlie\"");

                    OpenDALOperations<List<UserProfile>> listOps = template.ops(
                            new JacksonOpenDALSerializer<>(mapper, new TypeReference<List<UserProfile>>() {}));
                    listOps.write("users/batch.json", List.of(profile));
                    assertThat(listOps.read("users/batch.json")).containsExactly(profile);

                    OpenDALOperations<List<NotificationEvent>> polymorphicListOps = template.ops(
                            new JacksonOpenDALSerializer<>(mapper, new TypeReference<List<NotificationEvent>>() {}));
                    List<NotificationEvent> events =
                            List.of(new EmailEvent("alice@example.com"), new SmsEvent("+12025550123"));
                    polymorphicListOps.write("events/batch.json", events);
                    assertThat(new String(operator.read("events/batch.json"), StandardCharsets.UTF_8))
                            .contains("\"kind\":\"email\"")
                            .contains("\"kind\":\"sms\"");
                    assertThat(polymorphicListOps.read("events/batch.json")).isEqualTo(events);
                });
    }

    @Test
    void doesNotFailWhenMultipleNonPrimaryObjectMappersExist() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OpenDALAutoConfiguration.class))
                .withUserConfiguration(TwoNonPrimaryObjectMappersConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(OpenDALSerializerFactory.class);
                    assertThat(context).doesNotHaveBean(OpenDALTemplate.class);
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OpenDALAutoConfiguration.class))
                .withUserConfiguration(TwoNonPrimaryObjectMappersConfig.class)
                .withPropertyValues("opendal.scheme=memory")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
                    UserProfile profile = new UserProfile("Dana", 11, Instant.EPOCH);
                    template.ops(UserProfile.class).write("users/dana.json", profile);
                    assertThat(template.ops(UserProfile.class).read("users/dana.json"))
                            .isEqualTo(profile);
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OpenDALAutoConfiguration.class))
                .withUserConfiguration(PrimaryAndSecondaryObjectMappersConfig.class)
                .withPropertyValues("opendal.scheme=memory")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
                    Operator operator = context.getBean(Operator.class);
                    UserProfile profile = new UserProfile("Eli", 15, Instant.EPOCH);
                    template.ops(UserProfile.class).write("users/eli.json", profile);
                    assertThat(new String(operator.read("users/eli.json"), StandardCharsets.UTF_8))
                            .contains("\"user_name\":\"Eli\"");
                });
    }

    @Test
    void resolvesNamedOperatorsAndCachesNamedTemplates() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.operators.archive.scheme=memory")
                .run(context -> {
                    OpenDALTemplate defaultTemplate = context.getBean(OpenDALTemplate.class);
                    OpenDALTemplate archiveTemplate = defaultTemplate.forOperator("archive");
                    assertThat(defaultTemplate.forOperator("archive")).isSameAs(archiveTemplate);

                    defaultTemplate.ops(String.class).write("key.txt", "from-default");
                    archiveTemplate.ops(String.class).write("key.txt", "from-archive");

                    assertThat(defaultTemplate.ops(String.class).read("key.txt"))
                            .isEqualTo("from-default");
                    assertThat(archiveTemplate.ops(String.class).read("key.txt"))
                            .isEqualTo("from-archive");

                    assertThatThrownBy(() -> defaultTemplate.forOperator("missing"))
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("missing");
                });
    }

    @Test
    void fallsBackToDefaultSerializerFactoryWhenJacksonAbsent() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OpenDALAutoConfiguration.class))
                .withClassLoader(new FilteredClassLoader("com.fasterxml.jackson"))
                .withPropertyValues("opendal.scheme=memory")
                .run(context -> {
                    assertThat(context.getBean(OpenDALSerializerFactory.class))
                            .isInstanceOf(DefaultOpenDALSerializerFactory.class);

                    OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
                    template.ops(String.class).write("plain.txt", "no-jackson");
                    assertThat(template.ops(String.class).read("plain.txt")).isEqualTo("no-jackson");

                    assertThatThrownBy(() -> template.ops(UserProfile.class))
                            .isInstanceOf(OpenDALSerializationException.class)
                            .hasMessageContaining("jackson-databind");
                });
    }

    @Test
    void handlesBlockingOnlyCustomOperatorAndFailedAsyncSerialization() {
        contextRunner.withUserConfiguration(BlockingOnlyOperatorConfig.class).run(context -> {
            OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
            template.ops(String.class).write("sync.txt", "ok");
            assertThat(template.ops(String.class).read("sync.txt")).isEqualTo("ok");

            assertThatThrownBy(() -> template.ops(String.class).readAsync("sync.txt"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("No OpenDAL AsyncOperator");
        });

        contextRunner.withPropertyValues("opendal.scheme=memory").run(context -> {
            OpenDALTemplate template = context.getBean(OpenDALTemplate.class);
            OpenDALOperations<String> failingOps = template.ops(new OpenDALSerializer<>() {
                @Override
                public byte[] serialize(String value) {
                    throw new OpenDALSerializationException("boom");
                }

                @Override
                public String deserialize(byte[] bytes) {
                    return new String(bytes, StandardCharsets.UTF_8);
                }
            });

            assertThatThrownBy(() -> failingOps.writeAsync("bad.txt", "x").join())
                    .isInstanceOf(CompletionException.class)
                    .hasCauseInstanceOf(OpenDALSerializationException.class);
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class SnakeCaseJacksonConfig {

        @Bean
        ObjectMapper customObjectMapper() {
            return new ObjectMapper()
                    .findAndRegisterModules()
                    .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class BlockingOnlyOperatorConfig {

        @Bean(destroyMethod = "close")
        Operator customOperator() {
            return Operator.of("memory", Map.of());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TwoNonPrimaryObjectMappersConfig {

        @Bean
        ObjectMapper firstObjectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        ObjectMapper secondObjectMapper() {
            return new ObjectMapper()
                    .findAndRegisterModules()
                    .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class PrimaryAndSecondaryObjectMappersConfig {

        @Bean
        @Primary
        ObjectMapper primarySnakeCaseMapper() {
            return new ObjectMapper()
                    .findAndRegisterModules()
                    .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        }

        @Bean
        ObjectMapper secondaryCamelCaseMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }
}
