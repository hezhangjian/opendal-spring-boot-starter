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

import org.apache.opendal.AsyncOperator;

/**
 * Callback interface for customizing auto-configured {@link AsyncOperator} instances
 * before deriving blocking {@link org.apache.opendal.Operator} handles.
 *
 * <p>If an implementation returns a new {@link AsyncOperator} (for example by calling
 * {@link AsyncOperator#layer(org.apache.opendal.Layer)}), {@link OpenDALOperatorFactory}
 * automatically closes the replaced instance to prevent native handle leaks.</p>
 */
@FunctionalInterface
public interface OpenDALOperatorCustomizer {

    /**
     * Customizes the given operator.
     *
     * @param name operator name ({@link OpenDALProperties#DEFAULT_OPERATOR_NAME} for the top-level default operator,
     *             or the key under {@code opendal.operators})
     * @param operator the operator to customize
     * @return the customized operator (must not be {@code null})
     */
    AsyncOperator customize(String name, AsyncOperator operator);
}
