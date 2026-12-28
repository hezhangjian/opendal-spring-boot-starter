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

/**
 * Factory resolving {@link OpenDALSerializer} instances for target Java types.
 */
@FunctionalInterface
public interface OpenDALSerializerFactory {

    /**
     * Returns a serializer for the requested type.
     *
     * @param type target Java class
     * @param <T> target type
     * @return serializer capable of encoding and decoding {@code T}
     */
    <T> OpenDALSerializer<T> getSerializer(Class<T> type);
}
