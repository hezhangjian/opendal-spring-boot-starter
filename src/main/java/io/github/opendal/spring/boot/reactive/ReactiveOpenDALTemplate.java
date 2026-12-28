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

import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import io.github.opendal.spring.boot.core.OpenDALSerializer;
import io.github.opendal.spring.boot.core.OpenDALSerializerFactory;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.opendal.AsyncOperator;
import org.springframework.lang.Nullable;

/**
 * Reactive Spring template providing cold, lazy Project Reactor storage operations with typed
 * serialization on top of an Apache OpenDAL {@link AsyncOperator}.
 */
public class ReactiveOpenDALTemplate {

    private final AsyncOperator asyncOperator;
    private final OpenDALSerializerFactory serializerFactory;

    @Nullable
    private final OpenDALOperatorRegistry registry;

    private final Map<Class<?>, ReactiveOpenDALOperations<?>> operationsByType = new ConcurrentHashMap<>();
    private final Map<String, ReactiveOpenDALTemplate> namedTemplates = new ConcurrentHashMap<>();

    public ReactiveOpenDALTemplate(AsyncOperator asyncOperator, OpenDALSerializerFactory serializerFactory) {
        this(asyncOperator, serializerFactory, null);
    }

    public ReactiveOpenDALTemplate(
            AsyncOperator asyncOperator,
            OpenDALSerializerFactory serializerFactory,
            @Nullable OpenDALOperatorRegistry registry) {
        this.asyncOperator = Objects.requireNonNull(asyncOperator, "asyncOperator");
        this.serializerFactory = Objects.requireNonNull(serializerFactory, "serializerFactory");
        this.registry = registry;
    }

    public AsyncOperator getAsyncOperator() {
        return asyncOperator;
    }

    public OpenDALSerializerFactory getSerializerFactory() {
        return serializerFactory;
    }

    /**
     * Returns typed {@link ReactiveOpenDALOperations} using the configured {@link OpenDALSerializerFactory}.
     */
    @SuppressWarnings("unchecked")
    public <T> ReactiveOpenDALOperations<T> ops(Class<T> type) {
        Objects.requireNonNull(type, "type");
        return (ReactiveOpenDALOperations<T>) operationsByType.computeIfAbsent(type, target -> {
            OpenDALSerializer<T> serializer = Objects.requireNonNull(
                    (OpenDALSerializer<T>) serializerFactory.getSerializer(target),
                    () -> "OpenDALSerializerFactory returned null for type " + target.getName());
            return new DefaultReactiveOpenDALOperations<>(asyncOperator, serializer);
        });
    }

    /**
     * Returns typed {@link ReactiveOpenDALOperations} backed by an explicit {@link OpenDALSerializer}.
     */
    public <T> ReactiveOpenDALOperations<T> ops(OpenDALSerializer<T> serializer) {
        Objects.requireNonNull(serializer, "serializer");
        return new DefaultReactiveOpenDALOperations<>(asyncOperator, serializer);
    }

    /**
     * Returns a reactive template bound to the named operator registered under {@code opendal.operators.<name>}.
     */
    public ReactiveOpenDALTemplate forOperator(String operatorName) {
        Objects.requireNonNull(operatorName, "operatorName");
        if (registry == null) {
            throw new IllegalStateException(
                    "No OpenDALOperatorRegistry is attached to this ReactiveOpenDALTemplate to resolve named operator '"
                            + operatorName
                            + "'.");
        }
        return namedTemplates.computeIfAbsent(operatorName, name -> {
            AsyncOperator namedAsyncOp = registry.getAsyncOperator(name);
            return new ReactiveOpenDALTemplate(namedAsyncOp, serializerFactory, registry);
        });
    }
}
