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

import org.apache.opendal.Entry;
import org.apache.opendal.ListOptions;
import org.apache.opendal.Metadata;
import org.apache.opendal.ReadOptions;
import org.apache.opendal.WriteOptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Cold, lazy Project Reactor storage operations backed by Apache OpenDAL {@link org.apache.opendal.AsyncOperator},
 * obtained via {@link ReactiveOpenDALTemplate}.
 *
 * <p>Every returned {@link Mono} and {@link Flux} defers serialization and native OpenDAL future creation
 * until subscription, supporting safe retries and re-subscription.</p>
 *
 * @param <T> serialized value type
 */
public interface ReactiveOpenDALOperations<T> {

    Mono<Void> write(String path, T entity);

    Mono<Void> write(String path, T entity, WriteOptions options);

    Mono<T> read(String path);

    Mono<T> read(String path, ReadOptions options);

    Mono<Boolean> exists(String path);

    Mono<Metadata> stat(String path);

    Mono<Void> delete(String path);

    Flux<Entry> list(String path);

    Flux<Entry> list(String path, ListOptions options);
}
