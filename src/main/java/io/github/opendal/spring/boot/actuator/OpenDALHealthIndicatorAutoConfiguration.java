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

import io.github.opendal.spring.boot.autoconfigure.OpenDALAutoConfiguration;
import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import io.github.opendal.spring.boot.autoconfigure.OpenDALProperties;
import org.apache.opendal.Operator;
import org.springframework.boot.actuate.autoconfigure.health.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Auto-configuration for {@link OpenDALHealthIndicator} when Spring Boot Actuator is present.
 */
@AutoConfiguration(after = OpenDALAutoConfiguration.class)
@ConditionalOnClass(
        value = Operator.class,
        name = {
            "org.springframework.boot.actuate.health.HealthIndicator",
            "org.springframework.boot.actuate.autoconfigure.health.ConditionalOnEnabledHealthIndicator"
        })
@ConditionalOnProperty(prefix = "opendal", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnBean(OpenDALOperatorRegistry.class)
public class OpenDALHealthIndicatorAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnEnabledHealthIndicator("opendal")
    static class HealthIndicatorConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = "opendalHealthIndicator", value = OpenDALHealthIndicator.class)
        OpenDALHealthIndicator opendalHealthIndicator(OpenDALOperatorRegistry registry, OpenDALProperties properties) {
            return new OpenDALHealthIndicator(registry, properties.getHealth().getPath());
        }
    }
}
