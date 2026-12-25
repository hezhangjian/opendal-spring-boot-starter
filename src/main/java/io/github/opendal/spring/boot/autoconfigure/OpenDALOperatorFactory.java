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

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.opendal.AsyncExecutor;
import org.apache.opendal.AsyncOperator;
import org.apache.opendal.Layer;
import org.apache.opendal.layer.ConcurrentLimitLayer;
import org.apache.opendal.layer.LoggingLayer;
import org.apache.opendal.layer.MimeGuessLayer;
import org.apache.opendal.layer.RetryLayer;
import org.apache.opendal.layer.ThrottleLayer;
import org.apache.opendal.layer.TimeoutLayer;
import org.springframework.lang.Nullable;
import org.springframework.util.StringUtils;

/**
 * Creates configured {@link AsyncOperator} instances with built-in OpenDAL layers and customizers,
 * ensuring intermediate native handles are always closed on layering or failure.
 */
public class OpenDALOperatorFactory {

    @Nullable
    private final AsyncExecutor executor;

    private final List<OpenDALOperatorCustomizer> customizers;

    public OpenDALOperatorFactory(@Nullable AsyncExecutor executor, List<OpenDALOperatorCustomizer> customizers) {
        this.executor = executor;
        this.customizers = customizers != null ? List.copyOf(customizers) : Collections.emptyList();
    }

    /**
     * Creates a new {@link AsyncOperator} from the given properties.
     *
     * @param name logical name of the operator
     * @param properties operator configuration
     * @return a configured {@link AsyncOperator} that the caller owns and must close
     */
    public AsyncOperator createAsyncOperator(String name, OpenDALProperties.OperatorProperties properties) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(properties, "properties");

        String scheme = properties.getScheme();
        if (!StringUtils.hasText(scheme)) {
            throw new IllegalStateException("OpenDAL operator '" + name + "' must configure a non-empty 'scheme'.");
        }

        Map<String, String> options = new LinkedHashMap<>();
        if (properties.getOptions() != null) {
            options.putAll(properties.getOptions());
        }

        List<Layer> layers = buildLayers(name, properties.getLayers());
        AsyncOperator current = AsyncOperator.of(scheme.trim(), options, executor);
        try {
            for (Layer layer : layers) {
                AsyncOperator previous = current;
                current = previous.layer(layer);
                previous.close();
            }
            for (OpenDALOperatorCustomizer customizer : customizers) {
                AsyncOperator customized = customizer.customize(name, current);
                if (customized == null) {
                    throw new IllegalStateException(
                            "OpenDALOperatorCustomizer returned null for operator '" + name + "'");
                }
                if (customized != current) {
                    AsyncOperator previous = current;
                    current = customized;
                    previous.close();
                }
            }
            return current;
        } catch (RuntimeException | Error ex) {
            try {
                current.close();
            } catch (Throwable closeEx) {
                ex.addSuppressed(closeEx);
            }
            throw ex;
        }
    }

    /**
     * Builds the ordered list of built-in layers for an operator.
     *
     * <p>Order follows OpenDAL recommendations: {@link TimeoutLayer} is applied before
     * {@link RetryLayer} so each retry attempt receives its own timeout budget, and
     * {@link LoggingLayer} is applied outermost.</p>
     */
    List<Layer> buildLayers(String name, @Nullable OpenDALProperties.LayersProperties layersConfig) {
        if (layersConfig == null) {
            return Collections.emptyList();
        }

        List<Layer> layers = new ArrayList<>();

        if (layersConfig.getMimeGuess() != null && layersConfig.getMimeGuess().isEnabled()) {
            layers.add(new MimeGuessLayer());
        }

        OpenDALProperties.TimeoutProperties timeout = layersConfig.getTimeout();
        if (timeout != null && timeout.isEnabled()) {
            TimeoutLayer.TimeoutLayerBuilder builder = TimeoutLayer.builder();
            if (timeout.getTimeout() != null) {
                builder.timeout(timeout.getTimeout());
            }
            if (timeout.getIoTimeout() != null) {
                builder.ioTimeout(timeout.getIoTimeout());
            }
            if (timeout.getOperationTimeouts() != null) {
                for (Map.Entry<TimeoutLayer.Operation, Duration> entry :
                        timeout.getOperationTimeouts().entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        builder.operationTimeout(entry.getKey(), entry.getValue());
                    }
                }
            }
            layers.add(builder.build());
        }

        OpenDALProperties.RetryProperties retry = layersConfig.getRetry();
        if (retry != null && retry.isEnabled()) {
            RetryLayer.RetryLayerBuilder builder = RetryLayer.builder()
                    .jitter(retry.isJitter())
                    .factor(retry.getFactor())
                    .maxTimes(retry.getMaxTimes());
            if (retry.getMinDelay() != null) {
                builder.minDelay(retry.getMinDelay());
            }
            if (retry.getMaxDelay() != null) {
                builder.maxDelay(retry.getMaxDelay());
            }
            layers.add(builder.build());
        }

        OpenDALProperties.ConcurrentLimitProperties concurrentLimit = layersConfig.getConcurrentLimit();
        if (concurrentLimit != null && concurrentLimit.isEnabled()) {
            ConcurrentLimitLayer.ConcurrentLimitLayerBuilder builder =
                    ConcurrentLimitLayer.builder(concurrentLimit.getPermits());
            if (concurrentLimit.getReadPermits() != null) {
                builder.readPermits(concurrentLimit.getReadPermits());
            }
            if (concurrentLimit.getWritePermits() != null) {
                builder.writePermits(concurrentLimit.getWritePermits());
            }
            if (concurrentLimit.getListPermits() != null) {
                builder.listPermits(concurrentLimit.getListPermits());
            }
            if (concurrentLimit.getHttpPermits() != null) {
                builder.httpPermits(concurrentLimit.getHttpPermits());
            }
            layers.add(builder.build());
        }

        OpenDALProperties.ThrottleProperties throttle = layersConfig.getThrottle();
        if (throttle != null && throttle.isEnabled()) {
            if (throttle.getBandwidth() == null || throttle.getBurst() == null) {
                throw new IllegalStateException("OpenDAL operator '"
                        + name
                        + "' enables throttle layer, so both 'bandwidth' and 'burst' must be configured.");
            }
            layers.add(new ThrottleLayer(throttle.getBandwidth(), throttle.getBurst()));
        }

        if (layersConfig.getLogging() != null && layersConfig.getLogging().isEnabled()) {
            layers.add(new LoggingLayer());
        }

        return layers;
    }
}
