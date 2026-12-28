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

import io.github.opendal.spring.boot.core.OpenDALSerializer;
import java.util.Objects;
import org.apache.opendal.AsyncOperator;
import org.apache.opendal.Entry;
import org.apache.opendal.ListOptions;
import org.apache.opendal.Metadata;
import org.apache.opendal.OpenDALException;
import org.apache.opendal.ReadOptions;
import org.apache.opendal.WriteOptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

final class DefaultReactiveOpenDALOperations<T> implements ReactiveOpenDALOperations<T> {

    private final AsyncOperator asyncOperator;
    private final OpenDALSerializer<T> serializer;

    DefaultReactiveOpenDALOperations(AsyncOperator asyncOperator, OpenDALSerializer<T> serializer) {
        this.asyncOperator = Objects.requireNonNull(asyncOperator, "asyncOperator");
        this.serializer = Objects.requireNonNull(serializer, "serializer");
    }

    @Override
    public Mono<Void> write(String path, T entity) {
        Objects.requireNonNull(path, "path");
        return Mono.fromFuture(() -> asyncOperator.write(path, serializer.serialize(entity)));
    }

    @Override
    public Mono<Void> write(String path, T entity, WriteOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return Mono.fromFuture(() -> asyncOperator.write(path, serializer.serialize(entity), options));
    }

    @Override
    public Mono<T> read(String path) {
        Objects.requireNonNull(path, "path");
        return Mono.fromFuture(() -> asyncOperator.read(path)).map(serializer::deserialize);
    }

    @Override
    public Mono<T> read(String path, ReadOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return Mono.fromFuture(() -> asyncOperator.read(path, options)).map(serializer::deserialize);
    }

    @Override
    public Mono<Boolean> exists(String path) {
        Objects.requireNonNull(path, "path");
        return Mono.fromFuture(() -> asyncOperator.stat(path))
                .thenReturn(Boolean.TRUE)
                .onErrorResume(
                        OpenDALException.class,
                        ex -> ex.getCode() == OpenDALException.Code.NotFound
                                ? Mono.just(Boolean.FALSE)
                                : Mono.error(ex));
    }

    @Override
    public Mono<Metadata> stat(String path) {
        Objects.requireNonNull(path, "path");
        return Mono.fromFuture(() -> asyncOperator.stat(path));
    }

    @Override
    public Mono<Void> delete(String path) {
        Objects.requireNonNull(path, "path");
        return Mono.fromFuture(() -> asyncOperator.delete(path));
    }

    @Override
    public Flux<Entry> list(String path) {
        Objects.requireNonNull(path, "path");
        return Mono.fromFuture(() -> asyncOperator.list(path)).flatMapMany(Flux::fromIterable);
    }

    @Override
    public Flux<Entry> list(String path, ListOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return Mono.fromFuture(() -> asyncOperator.list(path, options)).flatMapMany(Flux::fromIterable);
    }
}
