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

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Strategy interface for converting objects to and from raw bytes stored in OpenDAL.
 *
 * @param <T> target object type
 */
public interface OpenDALSerializer<T> {

    /**
     * Serializes the given non-null value into a byte array.
     *
     * @param value value to serialize
     * @return serialized bytes
     * @throws OpenDALSerializationException if serialization fails
     */
    byte[] serialize(T value) throws OpenDALSerializationException;

    /**
     * Deserializes the given byte array into an object instance.
     *
     * @param bytes raw bytes read from OpenDAL
     * @return deserialized value
     * @throws OpenDALSerializationException if deserialization fails
     */
    T deserialize(byte[] bytes) throws OpenDALSerializationException;

    /**
     * Returns a pass-through serializer for raw {@code byte[]} payloads.
     */
    static OpenDALSerializer<byte[]> byteArray() {
        return ByteArrayOpenDALSerializer.INSTANCE;
    }

    /**
     * Returns a UTF-8 serializer for plain {@link String} payloads.
     */
    static OpenDALSerializer<String> utf8String() {
        return Utf8StringOpenDALSerializer.INSTANCE;
    }
}

enum ByteArrayOpenDALSerializer implements OpenDALSerializer<byte[]> {
    INSTANCE;

    @Override
    public byte[] serialize(byte[] value) {
        return Objects.requireNonNull(value, "value must not be null");
    }

    @Override
    public byte[] deserialize(byte[] bytes) {
        return Objects.requireNonNull(bytes, "bytes must not be null");
    }
}

enum Utf8StringOpenDALSerializer implements OpenDALSerializer<String> {
    INSTANCE;

    @Override
    public byte[] serialize(String value) {
        Objects.requireNonNull(value, "value must not be null");
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String deserialize(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes must not be null");
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
