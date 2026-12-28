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

import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.opendal.AsyncOperator;
import org.apache.opendal.Operator;
import org.springframework.lang.Nullable;

/**
 * High-level Spring template providing typed object serialization and storage operations on top of
 * managed Apache OpenDAL {@link Operator} and {@link AsyncOperator} handles.
 */
public class OpenDALTemplate {

    private final Operator operator;

    @Nullable
    private final AsyncOperator asyncOperator;

    private final OpenDALSerializerFactory serializerFactory;

    @Nullable
    private final OpenDALOperatorRegistry registry;

    private final Map<Class<?>, OpenDALOperations<?>> operationsByType = new ConcurrentHashMap<>();
    private final Map<String, OpenDALTemplate> namedTemplates = new ConcurrentHashMap<>();

    public OpenDALTemplate(Operator operator, OpenDALSerializerFactory serializerFactory) {
        this(operator, null, serializerFactory, null);
    }

    public OpenDALTemplate(
            Operator operator, @Nullable AsyncOperator asyncOperator, OpenDALSerializerFactory serializerFactory) {
        this(operator, asyncOperator, serializerFactory, null);
    }

    public OpenDALTemplate(
            Operator operator,
            @Nullable AsyncOperator asyncOperator,
            OpenDALSerializerFactory serializerFactory,
            @Nullable OpenDALOperatorRegistry registry) {
        this.operator = Objects.requireNonNull(operator, "operator");
        this.asyncOperator = asyncOperator;
        this.serializerFactory = Objects.requireNonNull(serializerFactory, "serializerFactory");
        this.registry = registry;
    }

    public Operator getOperator() {
        return operator;
    }

    @Nullable
    public AsyncOperator getAsyncOperator() {
        return asyncOperator;
    }

    public OpenDALSerializerFactory getSerializerFactory() {
        return serializerFactory;
    }

    /**
     * Returns typed {@link OpenDALOperations} using the configured {@link OpenDALSerializerFactory}.
     */
    @SuppressWarnings("unchecked")
    public <T> OpenDALOperations<T> ops(Class<T> type) {
        Objects.requireNonNull(type, "type");
        return (OpenDALOperations<T>) operationsByType.computeIfAbsent(type, target -> {
            OpenDALSerializer<T> serializer = Objects.requireNonNull(
                    (OpenDALSerializer<T>) serializerFactory.getSerializer(target),
                    () -> "OpenDALSerializerFactory returned null for type " + target.getName());
            return new DefaultOpenDALOperations<>(operator, asyncOperator, serializer);
        });
    }

    /**
     * Returns typed {@link OpenDALOperations} backed by an explicit {@link OpenDALSerializer}
     * (useful for generic container types via {@link JacksonOpenDALSerializer}).
     */
    public <T> OpenDALOperations<T> ops(OpenDALSerializer<T> serializer) {
        Objects.requireNonNull(serializer, "serializer");
        return new DefaultOpenDALOperations<>(operator, asyncOperator, serializer);
    }

    /**
     * Returns a template bound to the named operator registered under {@code opendal.operators.<name>}.
     */
    public OpenDALTemplate forOperator(String operatorName) {
        Objects.requireNonNull(operatorName, "operatorName");
        if (registry == null) {
            throw new IllegalStateException(
                    "No OpenDALOperatorRegistry is attached to this OpenDALTemplate to resolve named operator '"
                            + operatorName
                            + "'.");
        }
        return namedTemplates.computeIfAbsent(operatorName, name -> {
            Operator namedOp = registry.getOperator(name);
            AsyncOperator namedAsyncOp = registry.findAsyncOperator(name).orElse(null);
            return new OpenDALTemplate(namedOp, namedAsyncOp, serializerFactory, registry);
        });
    }
}
