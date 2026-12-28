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

package io.github.opendal.spring.boot.reactive;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.opendal.spring.boot.autoconfigure.OpenDALAutoConfiguration;
import io.github.opendal.spring.boot.core.OpenDALSerializationException;
import io.github.opendal.spring.boot.core.OpenDALSerializer;
import io.github.opendal.spring.boot.core.OpenDALTemplate;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.opendal.Entry;
import org.apache.opendal.ListOptions;
import org.apache.opendal.OpenDALException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.retry.Retry;

class ReactiveOpenDALTemplateTest {

    public record EventPayload(String id, Instant timestamp) {}

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    OpenDALAutoConfiguration.class,
                    OpenDALReactiveAutoConfiguration.class));

    @Test
    void executesReactiveCrudExistsStatListAndNamedOperators() {
        contextRunner
                .withPropertyValues("opendal.scheme=memory", "opendal.operators.secondary.scheme=memory")
                .run(context -> {
                    ReactiveOpenDALTemplate template = context.getBean(ReactiveOpenDALTemplate.class);
                    ReactiveOpenDALOperations<EventPayload> ops = template.ops(EventPayload.class);

                    EventPayload e1 = new EventPayload("ev-1", Instant.parse("2026-12-28T08:00:00Z"));
                    EventPayload e2 = new EventPayload("ev-2", Instant.parse("2026-12-28T09:00:00Z"));

                    StepVerifier.create(ops.exists("events/ev-1.json"))
                            .expectNext(false)
                            .verifyComplete();

                    StepVerifier.create(ops.write("events/ev-1.json", e1).then(ops.write("events/ev-2.json", e2)))
                            .verifyComplete();

                    StepVerifier.create(ops.exists("events/ev-1.json"))
                            .expectNext(true)
                            .verifyComplete();

                    StepVerifier.create(ops.read("events/ev-1.json"))
                            .expectNext(e1)
                            .verifyComplete();

                    StepVerifier.create(ops.stat("events/ev-1.json"))
                            .assertNext(meta -> assertThat(meta.isFile()).isTrue())
                            .verifyComplete();

                    StepVerifier.create(ops.list(
                                            "events/",
                                            ListOptions.builder()
                                                    .recursive(true)
                                                    .build())
                                    .map(Entry::getPath)
                                    .collectList())
                            .assertNext(paths -> assertThat(paths).contains("events/ev-1.json", "events/ev-2.json"))
                            .verifyComplete();

                    // Named operator isolation
                    ReactiveOpenDALTemplate secondary = template.forOperator("secondary");
                    StepVerifier.create(secondary.ops(String.class).write("events/ev-1.json", "secondary-only"))
                            .verifyComplete();
                    StepVerifier.create(secondary.ops(String.class).read("events/ev-1.json"))
                            .expectNext("secondary-only")
                            .verifyComplete();
                    StepVerifier.create(ops.read("events/ev-1.json"))
                            .expectNext(e1)
                            .verifyComplete();

                    StepVerifier.create(ops.delete("events/ev-1.json").then(ops.exists("events/ev-1.json")))
                            .expectNext(false)
                            .verifyComplete();
                });
    }

    @Test
    void operationsAreColdLazySafeToRetryAndDeferSerializationErrors() {
        contextRunner.withPropertyValues("opendal.scheme=memory").run(context -> {
            ReactiveOpenDALTemplate template = context.getBean(ReactiveOpenDALTemplate.class);
            AtomicInteger serializeCalls = new AtomicInteger();
            AtomicInteger deserializeCalls = new AtomicInteger();

            ReactiveOpenDALOperations<String> countingOps = template.ops(new OpenDALSerializer<>() {
                @Override
                public byte[] serialize(String value) {
                    serializeCalls.incrementAndGet();
                    return value.getBytes(StandardCharsets.UTF_8);
                }

                @Override
                public String deserialize(byte[] bytes) {
                    deserializeCalls.incrementAndGet();
                    return new String(bytes, StandardCharsets.UTF_8);
                }
            });

            // 1. Building write Mono does not serialize or write until subscribed
            Mono<Void> coldWrite = countingOps.write("cold/item.txt", "v1");
            assertThat(serializeCalls.get()).isZero();
            StepVerifier.create(countingOps.exists("cold/item.txt"))
                    .expectNext(false)
                    .verifyComplete();

            StepVerifier.create(coldWrite).verifyComplete();
            assertThat(serializeCalls.get()).isEqualTo(1);

            // 2. Resubscribing re-executes a fresh write and read
            StepVerifier.create(countingOps.write("cold/item.txt", "v2")).verifyComplete();
            Mono<String> coldRead = countingOps.read("cold/item.txt");
            assertThat(deserializeCalls.get()).isZero();
            StepVerifier.create(coldRead).expectNext("v2").verifyComplete();

            StepVerifier.create(coldWrite).verifyComplete();
            StepVerifier.create(coldRead).expectNext("v1").verifyComplete();
            assertThat(deserializeCalls.get()).isEqualTo(2);

            // 3. Retry issues a fresh native read future
            StepVerifier.create(countingOps
                            .read("cold/retry.txt")
                            .retryWhen(Retry.max(1)
                                    .filter(ex -> ex instanceof OpenDALException odEx
                                            && odEx.getCode() == OpenDALException.Code.NotFound)
                                    .doBeforeRetryAsync(signal -> countingOps.write("cold/retry.txt", "recovered"))))
                    .expectNext("recovered")
                    .verifyComplete();

            // 4. Serialization failure is emitted lazily via onError, not thrown on Mono assembly
            ReactiveOpenDALOperations<String> failingOps = template.ops(new OpenDALSerializer<>() {
                @Override
                public byte[] serialize(String value) {
                    throw new OpenDALSerializationException("encode-error");
                }

                @Override
                public String deserialize(byte[] bytes) {
                    return new String(bytes, StandardCharsets.UTF_8);
                }
            });

            Mono<Void> failingWrite = failingOps.write("cold/fail.txt", "payload");
            StepVerifier.create(failingWrite)
                    .expectErrorSatisfies(err -> assertThat(err)
                            .isInstanceOf(OpenDALSerializationException.class)
                            .hasMessage("encode-error"))
                    .verify();
        });
    }

    @Test
    void skipsReactiveAutoConfigurationWhenReactorIsAbsent() {
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(OpenDALAutoConfiguration.class, OpenDALReactiveAutoConfiguration.class))
                .withClassLoader(new FilteredClassLoader("reactor.core"))
                .withPropertyValues("opendal.scheme=memory")
                .run(context -> {
                    assertThat(context).hasSingleBean(OpenDALTemplate.class);
                    assertThat(context).doesNotHaveBean("reactiveOpenDALTemplate");
                });
    }
}
