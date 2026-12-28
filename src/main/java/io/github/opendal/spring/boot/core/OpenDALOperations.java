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

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.opendal.Entry;
import org.apache.opendal.ListOptions;
import org.apache.opendal.Metadata;
import org.apache.opendal.ReadOptions;
import org.apache.opendal.WriteOptions;

/**
 * Typed storage operations backed by Apache OpenDAL {@link org.apache.opendal.Operator} and
 * {@link org.apache.opendal.AsyncOperator}, obtained via {@link OpenDALTemplate}.
 *
 * @param <T> serialized value type
 */
public interface OpenDALOperations<T> {

    void write(String path, T entity);

    void write(String path, T entity, WriteOptions options);

    T read(String path);

    T read(String path, ReadOptions options);

    boolean exists(String path);

    Metadata stat(String path);

    void delete(String path);

    List<Entry> list(String path);

    List<Entry> list(String path, ListOptions options);

    CompletableFuture<Void> writeAsync(String path, T entity);

    CompletableFuture<Void> writeAsync(String path, T entity, WriteOptions options);

    CompletableFuture<T> readAsync(String path);

    CompletableFuture<T> readAsync(String path, ReadOptions options);

    CompletableFuture<Boolean> existsAsync(String path);

    CompletableFuture<Metadata> statAsync(String path);

    CompletableFuture<Void> deleteAsync(String path);

    CompletableFuture<List<Entry>> listAsync(String path);

    CompletableFuture<List<Entry>> listAsync(String path, ListOptions options);
}
