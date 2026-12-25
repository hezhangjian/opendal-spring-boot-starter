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
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.opendal.layer.TimeoutLayer;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.util.StringUtils;

/**
 * Configuration properties for Apache OpenDAL Spring Boot auto-configuration.
 */
@ConfigurationProperties(prefix = "opendal")
public class OpenDALProperties {

    /**
     * Name assigned to the default operator when no named default operator is selected.
     */
    public static final String DEFAULT_OPERATOR_NAME = "default";

    /**
     * Valid named operator pattern (RFC 3986 URI scheme compatible for {@code opendal+<name>://}).
     */
    public static final Pattern VALID_OPERATOR_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9.-]*$");

    /**
     * Whether OpenDAL auto-configuration is enabled.
     */
    private boolean enabled = true;

    /**
     * Storage service scheme for the default operator (for example: "memory", "fs", "s3").
     */
    private String scheme;

    /**
     * Backend-specific configuration options for the default operator.
     */
    private Map<String, String> options = new LinkedHashMap<>();

    /**
     * Built-in OpenDAL layers to apply to the default operator.
     */
    @NestedConfigurationProperty
    private LayersProperties layers = new LayersProperties();

    /**
     * Name of an entry in {@code opendal.operators} to expose as the default operator bean
     * when {@code opendal.scheme} is not configured.
     */
    private String defaultOperator;

    /**
     * Optional configuration for a dedicated OpenDAL Tokio async executor.
     */
    @NestedConfigurationProperty
    private ExecutorProperties executor = new ExecutorProperties();

    /**
     * Health indicator configuration used when Spring Boot Actuator is on the classpath.
     */
    @NestedConfigurationProperty
    private HealthProperties health = new HealthProperties();

    /**
     * Additional named OpenDAL operators keyed by operator name (allowed characters: {@code [A-Za-z0-9.-]}).
     */
    private Map<String, OperatorProperties> operators = new LinkedHashMap<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getScheme() {
        return scheme;
    }

    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    public Map<String, String> getOptions() {
        return options;
    }

    public void setOptions(Map<String, String> options) {
        this.options = options != null ? options : new LinkedHashMap<>();
    }

    public LayersProperties getLayers() {
        return layers;
    }

    public void setLayers(LayersProperties layers) {
        this.layers = layers != null ? layers : new LayersProperties();
    }

    public String getDefaultOperator() {
        return defaultOperator;
    }

    public void setDefaultOperator(String defaultOperator) {
        this.defaultOperator = defaultOperator;
    }

    public ExecutorProperties getExecutor() {
        return executor;
    }

    public void setExecutor(ExecutorProperties executor) {
        this.executor = executor != null ? executor : new ExecutorProperties();
    }

    public HealthProperties getHealth() {
        return health;
    }

    public void setHealth(HealthProperties health) {
        this.health = health != null ? health : new HealthProperties();
    }

    public Map<String, OperatorProperties> getOperators() {
        return operators;
    }

    public void setOperators(Map<String, OperatorProperties> operators) {
        this.operators = operators != null ? operators : new LinkedHashMap<>();
    }

    /**
     * Validates that a named operator key is compatible with {@code opendal+<name>://} RFC 3986 URIs.
     */
    public static void validateOperatorName(String name) {
        if (!StringUtils.hasText(name) || !VALID_OPERATOR_NAME.matcher(name).matches()) {
            throw new IllegalStateException("Invalid OpenDAL operator name '"
                    + name
                    + "': must start with an ASCII letter or digit and contain only [A-Za-z0-9.-].");
        }
    }

    /**
     * Resolves the effective configuration for the default operator, or returns {@code null}
     * if neither {@code opendal.scheme} nor {@code opendal.default-operator} is configured.
     */
    public ResolvedOperator resolveDefaultOperator() {
        boolean hasTopLevelScheme = StringUtils.hasText(scheme);
        boolean hasDefaultName = StringUtils.hasText(defaultOperator);

        if (hasTopLevelScheme && hasDefaultName) {
            throw new IllegalStateException(
                    "Both 'opendal.scheme' and 'opendal.default-operator' are configured; configure only one.");
        }

        if (hasTopLevelScheme) {
            if (operators.containsKey(DEFAULT_OPERATOR_NAME)) {
                throw new IllegalStateException("Operator name '"
                        + DEFAULT_OPERATOR_NAME
                        + "' in 'opendal.operators' conflicts with top-level 'opendal.scheme'.");
            }
            OperatorProperties topLevel = new OperatorProperties();
            topLevel.setScheme(scheme);
            topLevel.setOptions(options);
            topLevel.setLayers(layers);
            return new ResolvedOperator(DEFAULT_OPERATOR_NAME, topLevel, false);
        }

        if (hasDefaultName) {
            validateOperatorName(defaultOperator);
            OperatorProperties named = operators.get(defaultOperator);
            if (named == null) {
                throw new IllegalStateException("Configured 'opendal.default-operator' ("
                        + defaultOperator
                        + ") was not found under 'opendal.operators'.");
            }
            return new ResolvedOperator(defaultOperator, named, true);
        }

        return null;
    }

    /**
     * Resolved default operator descriptor.
     */
    public static final class ResolvedOperator {
        private final String name;
        private final OperatorProperties properties;
        private final boolean fromNamedOperators;

        public ResolvedOperator(String name, OperatorProperties properties, boolean fromNamedOperators) {
            this.name = name;
            this.properties = properties;
            this.fromNamedOperators = fromNamedOperators;
        }

        public String getName() {
            return name;
        }

        public OperatorProperties getProperties() {
            return properties;
        }

        public boolean isFromNamedOperators() {
            return fromNamedOperators;
        }
    }

    /**
     * Configuration for a single OpenDAL operator instance.
     */
    public static class OperatorProperties {

        /**
         * Storage service scheme (for example: "memory", "fs", "s3").
         */
        private String scheme;

        /**
         * Backend-specific configuration options.
         */
        private Map<String, String> options = new LinkedHashMap<>();

        /**
         * Built-in OpenDAL layers to apply to this operator.
         */
        @NestedConfigurationProperty
        private LayersProperties layers = new LayersProperties();

        public String getScheme() {
            return scheme;
        }

        public void setScheme(String scheme) {
            this.scheme = scheme;
        }

        public Map<String, String> getOptions() {
            return options;
        }

        public void setOptions(Map<String, String> options) {
            this.options = options != null ? options : new LinkedHashMap<>();
        }

        public LayersProperties getLayers() {
            return layers;
        }

        public void setLayers(LayersProperties layers) {
            this.layers = layers != null ? layers : new LayersProperties();
        }
    }

    /**
     * Configuration for built-in OpenDAL layers.
     */
    public static class LayersProperties {

        /**
         * Retry layer configuration.
         */
        @NestedConfigurationProperty
        private RetryProperties retry = new RetryProperties();

        /**
         * Timeout layer configuration.
         */
        @NestedConfigurationProperty
        private TimeoutProperties timeout = new TimeoutProperties();

        /**
         * Concurrent limit layer configuration.
         */
        @NestedConfigurationProperty
        private ConcurrentLimitProperties concurrentLimit = new ConcurrentLimitProperties();

        /**
         * Bandwidth throttle layer configuration.
         */
        @NestedConfigurationProperty
        private ThrottleProperties throttle = new ThrottleProperties();

        /**
         * Logging layer configuration.
         */
        @NestedConfigurationProperty
        private ToggleLayerProperties logging = new ToggleLayerProperties();

        /**
         * MIME type guessing layer configuration.
         */
        @NestedConfigurationProperty
        private ToggleLayerProperties mimeGuess = new ToggleLayerProperties();

        public RetryProperties getRetry() {
            return retry;
        }

        public void setRetry(RetryProperties retry) {
            this.retry = retry != null ? retry : new RetryProperties();
        }

        public TimeoutProperties getTimeout() {
            return timeout;
        }

        public void setTimeout(TimeoutProperties timeout) {
            this.timeout = timeout != null ? timeout : new TimeoutProperties();
        }

        public ConcurrentLimitProperties getConcurrentLimit() {
            return concurrentLimit;
        }

        public void setConcurrentLimit(ConcurrentLimitProperties concurrentLimit) {
            this.concurrentLimit = concurrentLimit != null ? concurrentLimit : new ConcurrentLimitProperties();
        }

        public ThrottleProperties getThrottle() {
            return throttle;
        }

        public void setThrottle(ThrottleProperties throttle) {
            this.throttle = throttle != null ? throttle : new ThrottleProperties();
        }

        public ToggleLayerProperties getLogging() {
            return logging;
        }

        public void setLogging(ToggleLayerProperties logging) {
            this.logging = logging != null ? logging : new ToggleLayerProperties();
        }

        public ToggleLayerProperties getMimeGuess() {
            return mimeGuess;
        }

        public void setMimeGuess(ToggleLayerProperties mimeGuess) {
            this.mimeGuess = mimeGuess != null ? mimeGuess : new ToggleLayerProperties();
        }
    }

    /**
     * Simple enable/disable configuration for parameterless layers.
     */
    public static class ToggleLayerProperties {

        /**
         * Whether this layer is enabled.
         */
        private boolean enabled;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    /**
     * Configuration for {@link org.apache.opendal.layer.RetryLayer}.
     */
    public static class RetryProperties {

        /**
         * Whether the retry layer is enabled.
         */
        private boolean enabled;

        /**
         * Whether retry backoff delays are randomized with jitter.
         */
        private boolean jitter;

        /**
         * Exponential backoff multiplier applied after each failed attempt.
         */
        private float factor = 2.0f;

        /**
         * Delay before the first retry attempt.
         */
        private Duration minDelay = Duration.ofSeconds(1);

        /**
         * Maximum delay between retry attempts.
         */
        private Duration maxDelay = Duration.ofSeconds(60);

        /**
         * Maximum number of retry attempts.
         */
        private long maxTimes = 3;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isJitter() {
            return jitter;
        }

        public void setJitter(boolean jitter) {
            this.jitter = jitter;
        }

        public float getFactor() {
            return factor;
        }

        public void setFactor(float factor) {
            this.factor = factor;
        }

        public Duration getMinDelay() {
            return minDelay;
        }

        public void setMinDelay(Duration minDelay) {
            this.minDelay = minDelay;
        }

        public Duration getMaxDelay() {
            return maxDelay;
        }

        public void setMaxDelay(Duration maxDelay) {
            this.maxDelay = maxDelay;
        }

        public long getMaxTimes() {
            return maxTimes;
        }

        public void setMaxTimes(long maxTimes) {
            this.maxTimes = maxTimes;
        }
    }

    /**
     * Configuration for {@link org.apache.opendal.layer.TimeoutLayer}.
     */
    public static class TimeoutProperties {

        /**
         * Whether the timeout layer is enabled.
         */
        private boolean enabled;

        /**
         * Default timeout for control operations such as stat and rename.
         */
        private Duration timeout = Duration.ofSeconds(60);

        /**
         * Default timeout for individual I/O calls such as read and write.
         */
        private Duration ioTimeout = Duration.ofSeconds(10);

        /**
         * Optional per-operation timeout overrides.
         */
        private Map<TimeoutLayer.Operation, Duration> operationTimeouts = new EnumMap<>(TimeoutLayer.Operation.class);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

        public Duration getIoTimeout() {
            return ioTimeout;
        }

        public void setIoTimeout(Duration ioTimeout) {
            this.ioTimeout = ioTimeout;
        }

        public Map<TimeoutLayer.Operation, Duration> getOperationTimeouts() {
            return operationTimeouts;
        }

        public void setOperationTimeouts(Map<TimeoutLayer.Operation, Duration> operationTimeouts) {
            this.operationTimeouts =
                    operationTimeouts != null ? operationTimeouts : new EnumMap<>(TimeoutLayer.Operation.class);
        }
    }

    /**
     * Configuration for {@link org.apache.opendal.layer.ConcurrentLimitLayer}.
     */
    public static class ConcurrentLimitProperties {

        /**
         * Whether the concurrent limit layer is enabled.
         */
        private boolean enabled;

        /**
         * Shared concurrency limit for storage operations without a dedicated limit.
         */
        private long permits = 1024;

        /**
         * Optional dedicated concurrency limit for read operations.
         */
        private Long readPermits;

        /**
         * Optional dedicated concurrency limit for write operations.
         */
        private Long writePermits;

        /**
         * Optional dedicated concurrency limit for list operations.
         */
        private Long listPermits;

        /**
         * Optional independent concurrency limit for HTTP requests.
         */
        private Long httpPermits;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getPermits() {
            return permits;
        }

        public void setPermits(long permits) {
            this.permits = permits;
        }

        public Long getReadPermits() {
            return readPermits;
        }

        public void setReadPermits(Long readPermits) {
            this.readPermits = readPermits;
        }

        public Long getWritePermits() {
            return writePermits;
        }

        public void setWritePermits(Long writePermits) {
            this.writePermits = writePermits;
        }

        public Long getListPermits() {
            return listPermits;
        }

        public void setListPermits(Long listPermits) {
            this.listPermits = listPermits;
        }

        public Long getHttpPermits() {
            return httpPermits;
        }

        public void setHttpPermits(Long httpPermits) {
            this.httpPermits = httpPermits;
        }
    }

    /**
     * Configuration for {@link org.apache.opendal.layer.ThrottleLayer}.
     */
    public static class ThrottleProperties {

        /**
         * Whether the bandwidth throttle layer is enabled.
         */
        private boolean enabled;

        /**
         * Maximum throughput in bytes per second.
         */
        private Long bandwidth;

        /**
         * Maximum burst size in bytes.
         */
        private Long burst;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Long getBandwidth() {
            return bandwidth;
        }

        public void setBandwidth(Long bandwidth) {
            this.bandwidth = bandwidth;
        }

        public Long getBurst() {
            return burst;
        }

        public void setBurst(Long burst) {
            this.burst = burst;
        }
    }

    /**
     * Configuration for a dedicated OpenDAL Tokio {@link org.apache.opendal.AsyncExecutor}.
     */
    public static class ExecutorProperties {

        /**
         * Number of worker threads for the dedicated Tokio async executor.
         * When omitted or blank, OpenDAL's shared default executor is used.
         */
        private Integer threads;

        public Integer getThreads() {
            return threads;
        }

        public void setThreads(Integer threads) {
            this.threads = threads;
        }
    }

    /**
     * Configuration for the optional Actuator health indicator.
     */
    public static class HealthProperties {

        /**
         * Optional path probed via {@code stat} during health checks. When blank, the health indicator
         * performs an O(1) root {@code stat("")} probe (treating {@code NotFound} as reachable).
         */
        private String path = "";

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path != null ? path : "";
        }
    }
}
