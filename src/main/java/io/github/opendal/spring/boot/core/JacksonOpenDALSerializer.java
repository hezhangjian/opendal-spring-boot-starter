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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Objects;

/**
 * Jackson-backed {@link OpenDALSerializer} supporting both simple {@link Class} targets and generic
 * {@link TypeReference} / {@link JavaType} targets.
 *
 * @param <T> target object type
 */
public class JacksonOpenDALSerializer<T> implements OpenDALSerializer<T> {

    private final ObjectMapper objectMapper;
    private final JavaType javaType;

    public JacksonOpenDALSerializer(ObjectMapper objectMapper, Class<T> type) {
        this(
                Objects.requireNonNull(objectMapper, "objectMapper"),
                objectMapper.getTypeFactory().constructType(Objects.requireNonNull(type, "type")));
    }

    public JacksonOpenDALSerializer(ObjectMapper objectMapper, TypeReference<T> typeReference) {
        this(
                Objects.requireNonNull(objectMapper, "objectMapper"),
                objectMapper.getTypeFactory().constructType(Objects.requireNonNull(typeReference, "typeReference")));
    }

    public JacksonOpenDALSerializer(ObjectMapper objectMapper, JavaType javaType) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.javaType = Objects.requireNonNull(javaType, "javaType");
    }

    @Override
    public byte[] serialize(T value) {
        Objects.requireNonNull(value, "value must not be null");
        try {
            return objectMapper.writerFor(javaType).writeValueAsBytes(value);
        } catch (IOException ex) {
            throw new OpenDALSerializationException(
                    "Failed to serialize value of type " + javaType.toCanonical() + " as JSON", ex);
        }
    }

    @Override
    public T deserialize(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes must not be null");
        try {
            return objectMapper.readValue(bytes, javaType);
        } catch (IOException ex) {
            throw new OpenDALSerializationException(
                    "Failed to deserialize JSON bytes into " + javaType.toCanonical(), ex);
        }
    }
}
