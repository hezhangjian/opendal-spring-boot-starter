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

import java.util.Objects;

/**
 * Minimal {@link OpenDALSerializerFactory} supporting {@code byte[]} and UTF-8 {@link String}
 * payloads when Jackson is not on the classpath.
 */
public class DefaultOpenDALSerializerFactory implements OpenDALSerializerFactory {

    @Override
    @SuppressWarnings("unchecked")
    public <T> OpenDALSerializer<T> getSerializer(Class<T> type) {
        Objects.requireNonNull(type, "type");
        if (type == byte[].class) {
            return (OpenDALSerializer<T>) OpenDALSerializer.byteArray();
        }
        if (type == String.class) {
            return (OpenDALSerializer<T>) OpenDALSerializer.utf8String();
        }
        throw new OpenDALSerializationException("No OpenDALSerializer available for type "
                + type.getName()
                + ". Add 'com.fasterxml.jackson.core:jackson-databind' to the classpath or register a custom "
                + "OpenDALSerializerFactory bean.");
    }
}
