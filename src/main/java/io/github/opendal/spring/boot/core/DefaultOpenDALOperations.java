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
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.apache.opendal.AsyncOperator;
import org.apache.opendal.Entry;
import org.apache.opendal.ListOptions;
import org.apache.opendal.Metadata;
import org.apache.opendal.OpenDALException;
import org.apache.opendal.Operator;
import org.apache.opendal.ReadOptions;
import org.apache.opendal.WriteOptions;
import org.springframework.lang.Nullable;

final class DefaultOpenDALOperations<T> implements OpenDALOperations<T> {

    private final Operator operator;

    @Nullable
    private final AsyncOperator asyncOperator;

    private final OpenDALSerializer<T> serializer;

    DefaultOpenDALOperations(
            Operator operator, @Nullable AsyncOperator asyncOperator, OpenDALSerializer<T> serializer) {
        this.operator = Objects.requireNonNull(operator, "operator");
        this.asyncOperator = asyncOperator;
        this.serializer = Objects.requireNonNull(serializer, "serializer");
    }

    @Override
    public void write(String path, T entity) {
        Objects.requireNonNull(path, "path");
        byte[] bytes = serializer.serialize(entity);
        operator.write(path, bytes);
    }

    @Override
    public void write(String path, T entity, WriteOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        byte[] bytes = serializer.serialize(entity);
        operator.write(path, bytes, options);
    }

    @Override
    public T read(String path) {
        Objects.requireNonNull(path, "path");
        byte[] bytes = operator.read(path);
        return serializer.deserialize(bytes);
    }

    @Override
    public T read(String path, ReadOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        byte[] bytes = operator.read(path, options);
        return serializer.deserialize(bytes);
    }

    @Override
    public boolean exists(String path) {
        Objects.requireNonNull(path, "path");
        try {
            operator.stat(path);
            return true;
        } catch (OpenDALException ex) {
            if (ex.getCode() == OpenDALException.Code.NotFound) {
                return false;
            }
            throw ex;
        }
    }

    @Override
    public Metadata stat(String path) {
        Objects.requireNonNull(path, "path");
        return operator.stat(path);
    }

    @Override
    public void delete(String path) {
        Objects.requireNonNull(path, "path");
        operator.delete(path);
    }

    @Override
    public List<Entry> list(String path) {
        Objects.requireNonNull(path, "path");
        return operator.list(path);
    }

    @Override
    public List<Entry> list(String path, ListOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return operator.list(path, options);
    }

    @Override
    public CompletableFuture<Void> writeAsync(String path, T entity) {
        Objects.requireNonNull(path, "path");
        AsyncOperator asyncOp = requireAsyncOperator();
        final byte[] bytes;
        try {
            bytes = serializer.serialize(entity);
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
        return asyncOp.write(path, bytes);
    }

    @Override
    public CompletableFuture<Void> writeAsync(String path, T entity, WriteOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        AsyncOperator asyncOp = requireAsyncOperator();
        final byte[] bytes;
        try {
            bytes = serializer.serialize(entity);
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
        return asyncOp.write(path, bytes, options);
    }

    @Override
    public CompletableFuture<T> readAsync(String path) {
        Objects.requireNonNull(path, "path");
        return requireAsyncOperator().read(path).thenApply(serializer::deserialize);
    }

    @Override
    public CompletableFuture<T> readAsync(String path, ReadOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return requireAsyncOperator().read(path, options).thenApply(serializer::deserialize);
    }

    @Override
    public CompletableFuture<Boolean> existsAsync(String path) {
        Objects.requireNonNull(path, "path");
        return requireAsyncOperator().stat(path).handle((metadata, error) -> {
            if (error == null) {
                return Boolean.TRUE;
            }
            Throwable cause = unwrapCompletionException(error);
            if (cause instanceof OpenDALException openDalEx && openDalEx.getCode() == OpenDALException.Code.NotFound) {
                return Boolean.FALSE;
            }
            if (cause instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw new CompletionException(cause);
        });
    }

    @Override
    public CompletableFuture<Metadata> statAsync(String path) {
        Objects.requireNonNull(path, "path");
        return requireAsyncOperator().stat(path);
    }

    @Override
    public CompletableFuture<Void> deleteAsync(String path) {
        Objects.requireNonNull(path, "path");
        return requireAsyncOperator().delete(path);
    }

    @Override
    public CompletableFuture<List<Entry>> listAsync(String path) {
        Objects.requireNonNull(path, "path");
        return requireAsyncOperator().list(path);
    }

    @Override
    public CompletableFuture<List<Entry>> listAsync(String path, ListOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return requireAsyncOperator().list(path, options);
    }

    private AsyncOperator requireAsyncOperator() {
        if (asyncOperator == null) {
            throw new IllegalStateException(
                    "No OpenDAL AsyncOperator is available for asynchronous operations on this template.");
        }
        return asyncOperator;
    }

    private static Throwable unwrapCompletionException(Throwable throwable) {
        if (throwable instanceof CompletionException && throwable.getCause() != null) {
            return throwable.getCause();
        }
        return throwable;
    }
}
