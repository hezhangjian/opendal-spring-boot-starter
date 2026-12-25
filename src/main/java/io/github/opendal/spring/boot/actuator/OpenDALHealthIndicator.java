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

package io.github.opendal.spring.boot.actuator;

import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.apache.opendal.Capability;
import org.apache.opendal.OpenDALException;
import org.apache.opendal.Operator;
import org.apache.opendal.OperatorInfo;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.lang.Nullable;
import org.springframework.util.StringUtils;

/**
 * Spring Boot Actuator {@link org.springframework.boot.actuate.health.HealthIndicator}
 * for configured Apache OpenDAL {@link Operator} instances.
 */
public class OpenDALHealthIndicator extends AbstractHealthIndicator {

    private final OpenDALOperatorRegistry registry;
    private final String probePath;

    public OpenDALHealthIndicator(OpenDALOperatorRegistry registry) {
        this(registry, "");
    }

    public OpenDALHealthIndicator(OpenDALOperatorRegistry registry, @Nullable String probePath) {
        super("OpenDAL health check failed");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.probePath = probePath != null ? probePath.trim() : "";
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        Map<String, Operator> operators = registry.getOperators();
        if (operators.isEmpty()) {
            builder.status(Status.UNKNOWN).withDetail("reason", "No OpenDAL operators configured");
            return;
        }

        if (operators.size() == 1) {
            Map.Entry<String, Operator> entry = operators.entrySet().iterator().next();
            checkSingleOperator(entry.getKey(), entry.getValue(), builder);
            return;
        }

        boolean allUp = true;
        Map<String, Object> details = new LinkedHashMap<>();
        for (Map.Entry<String, Operator> entry : operators.entrySet()) {
            Health.Builder subBuilder = Health.up();
            checkSingleOperator(entry.getKey(), entry.getValue(), subBuilder);
            Health subHealth = subBuilder.build();
            if (!Status.UP.equals(subHealth.getStatus())) {
                allUp = false;
            }
            Map<String, Object> entryDetails = new LinkedHashMap<>();
            entryDetails.put("status", subHealth.getStatus().getCode());
            entryDetails.putAll(subHealth.getDetails());
            details.put(entry.getKey(), entryDetails);
        }

        if (allUp) {
            builder.up();
        } else {
            builder.down();
        }
        builder.withDetails(details);
    }

    private void checkSingleOperator(String operatorName, Operator operator, Health.Builder builder) {
        OperatorInfo info = operator.info;
        builder.withDetail("operator", operatorName);
        if (info != null) {
            builder.withDetail("scheme", info.getScheme());
            if (StringUtils.hasText(info.getName())) {
                builder.withDetail("name", info.getName());
            }
            if (StringUtils.hasText(info.getRoot())) {
                builder.withDetail("root", info.getRoot());
            }
        }

        if (operator.isDisposed()) {
            builder.down().withDetail("error", "OpenDAL operator is closed");
            return;
        }

        try {
            probe(operator);
            builder.up();
        } catch (RuntimeException ex) {
            builder.down(ex);
        }
    }

    private void probe(Operator operator) {
        if (StringUtils.hasText(probePath)) {
            operator.stat(probePath);
            return;
        }

        Capability capability = operator.info != null ? operator.info.getCapability() : null;
        if (capability != null && capability.isStat()) {
            try {
                operator.stat("");
            } catch (OpenDALException ex) {
                if (ex.getCode() != OpenDALException.Code.NotFound) {
                    throw ex;
                }
            }
            return;
        }

        if (capability != null && capability.isList()) {
            operator.list("");
        }
    }
}
