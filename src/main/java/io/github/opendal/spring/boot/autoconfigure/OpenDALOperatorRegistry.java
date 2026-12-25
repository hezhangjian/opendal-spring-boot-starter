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

package io.github.opendal.spring.boot.autoconfigure;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.apache.opendal.AsyncOperator;
import org.apache.opendal.NativeObject;
import org.apache.opendal.Operator;
import org.springframework.lang.Nullable;

/**
 * Registry holding the default and named OpenDAL {@link Operator} and {@link AsyncOperator}
 * instances configured in a Spring application context.
 *
 * <p>Owned named instances created by this registry are closed when {@link #close()} is invoked
 * on Spring context shutdown. Borrowed default beans managed directly by Spring are not closed
 * twice by the registry.</p>
 */
public class OpenDALOperatorRegistry implements AutoCloseable {

    @Nullable
    private final Operator defaultOperator;

    @Nullable
    private final AsyncOperator defaultAsyncOperator;

    private final Map<String, Operator> namedOperators;
    private final Map<String, AsyncOperator> namedAsyncOperators;
    private final List<NativeObject> ownedHandles;
    private final String defaultOperatorName;

    public OpenDALOperatorRegistry(
            OpenDALProperties properties,
            OpenDALOperatorFactory factory,
            @Nullable Operator defaultOperator,
            @Nullable AsyncOperator defaultAsyncOperator) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(factory, "factory");

        this.defaultOperator = defaultOperator;
        this.defaultAsyncOperator = defaultAsyncOperator;

        OpenDALProperties.ResolvedOperator resolvedDefault = properties.resolveDefaultOperator();
        this.defaultOperatorName =
                resolvedDefault != null ? resolvedDefault.getName() : OpenDALProperties.DEFAULT_OPERATOR_NAME;

        Map<String, Operator> blockingMap = new LinkedHashMap<>();
        Map<String, AsyncOperator> asyncMap = new LinkedHashMap<>();
        List<NativeObject> owned = new ArrayList<>();

        try {
            for (Map.Entry<String, OpenDALProperties.OperatorProperties> entry :
                    properties.getOperators().entrySet()) {
                String name = entry.getKey();
                OpenDALProperties.validateOperatorName(name);

                OpenDALProperties.OperatorProperties opProps = entry.getValue();
                if (opProps == null) {
                    throw new IllegalStateException(
                            "OpenDAL operator '" + name + "' under 'opendal.operators' must not be null.");
                }

                if (resolvedDefault != null
                        && resolvedDefault.isFromNamedOperators()
                        && resolvedDefault.getName().equals(name)) {
                    if (defaultOperator != null) {
                        blockingMap.put(name, defaultOperator);
                    }
                    if (defaultAsyncOperator != null) {
                        asyncMap.put(name, defaultAsyncOperator);
                    }
                    continue;
                }

                AsyncOperator asyncOp = factory.createAsyncOperator(name, opProps);
                owned.add(asyncOp);
                Operator blockingOp = asyncOp.blocking();
                owned.add(blockingOp);

                asyncMap.put(name, asyncOp);
                blockingMap.put(name, blockingOp);
            }
        } catch (RuntimeException | Error ex) {
            try {
                closeOwnedHandles(owned);
            } catch (Throwable closeEx) {
                ex.addSuppressed(closeEx);
            }
            throw ex;
        }

        this.namedOperators = Collections.unmodifiableMap(blockingMap);
        this.namedAsyncOperators = Collections.unmodifiableMap(asyncMap);
        this.ownedHandles = owned;
    }

    /**
     * Returns the default blocking {@link Operator}, if one is configured or registered.
     */
    public Optional<Operator> findDefaultOperator() {
        return Optional.ofNullable(defaultOperator);
    }

    /**
     * Returns the default blocking {@link Operator}, throwing if none is configured.
     */
    public Operator getDefaultOperator() {
        if (defaultOperator == null) {
            throw new IllegalStateException("No default OpenDAL Operator is available. Configure 'opendal.scheme', "
                    + "'opendal.default-operator', or register an Operator bean.");
        }
        return defaultOperator;
    }

    /**
     * Returns the default {@link AsyncOperator}, if one is configured or registered.
     */
    public Optional<AsyncOperator> findDefaultAsyncOperator() {
        return Optional.ofNullable(defaultAsyncOperator);
    }

    /**
     * Returns the default {@link AsyncOperator}, throwing if none is configured.
     */
    public AsyncOperator getDefaultAsyncOperator() {
        if (defaultAsyncOperator == null) {
            throw new IllegalStateException(
                    "No default OpenDAL AsyncOperator is available. Configure 'opendal.scheme', "
                            + "'opendal.default-operator', or register an AsyncOperator bean.");
        }
        return defaultAsyncOperator;
    }

    /**
     * Looks up a named blocking {@link Operator}.
     */
    public Optional<Operator> findOperator(String name) {
        Objects.requireNonNull(name, "name");
        Operator named = namedOperators.get(name);
        if (named != null) {
            return Optional.of(named);
        }
        if (defaultOperatorName.equals(name) && defaultOperator != null) {
            return Optional.of(defaultOperator);
        }
        return Optional.empty();
    }

    /**
     * Returns the named blocking {@link Operator}, throwing if no operator with that name exists.
     */
    public Operator getOperator(String name) {
        return findOperator(name)
                .orElseThrow(() -> new IllegalArgumentException("No OpenDAL Operator registered with name '" + name
                        + "'. Available: " + getAllOperatorNames()));
    }

    /**
     * Looks up a named {@link AsyncOperator}.
     */
    public Optional<AsyncOperator> findAsyncOperator(String name) {
        Objects.requireNonNull(name, "name");
        AsyncOperator named = namedAsyncOperators.get(name);
        if (named != null) {
            return Optional.of(named);
        }
        if (defaultOperatorName.equals(name) && defaultAsyncOperator != null) {
            return Optional.of(defaultAsyncOperator);
        }
        return Optional.empty();
    }

    /**
     * Returns the named {@link AsyncOperator}, throwing if no operator with that name exists.
     */
    public AsyncOperator getAsyncOperator(String name) {
        return findAsyncOperator(name)
                .orElseThrow(() ->
                        new IllegalArgumentException("No OpenDAL AsyncOperator registered with name '" + name + "'."));
    }

    /**
     * Returns the names of operators registered under {@code opendal.operators}.
     */
    public Set<String> getNamedOperatorNames() {
        return namedOperators.keySet();
    }

    /**
     * Returns an immutable map of all blocking operators managed or exposed by this registry,
     * keyed by logical name (including the default operator when present).
     */
    public Map<String, Operator> getOperators() {
        Map<String, Operator> all = new LinkedHashMap<>();
        if (defaultOperator != null && !namedOperators.containsKey(defaultOperatorName)) {
            all.put(defaultOperatorName, defaultOperator);
        }
        all.putAll(namedOperators);
        return Collections.unmodifiableMap(all);
    }

    private Set<String> getAllOperatorNames() {
        return getOperators().keySet();
    }

    @Override
    public void close() {
        closeOwnedHandles(ownedHandles);
    }

    private static void closeOwnedHandles(List<NativeObject> handles) {
        RuntimeException firstFailure = null;
        // Close in reverse creation order so blocking operators are closed before their async parents.
        for (int i = handles.size() - 1; i >= 0; i--) {
            try {
                handles.get(i).close();
            } catch (RuntimeException ex) {
                if (firstFailure == null) {
                    firstFailure = ex;
                } else {
                    firstFailure.addSuppressed(ex);
                }
            }
        }
        if (firstFailure != null) {
            throw firstFailure;
        }
    }
}
