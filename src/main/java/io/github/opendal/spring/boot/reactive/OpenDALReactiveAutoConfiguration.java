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

package io.github.opendal.spring.boot.reactive;

import io.github.opendal.spring.boot.autoconfigure.OpenDALAutoConfiguration;
import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import io.github.opendal.spring.boot.core.OpenDALSerializerFactory;
import org.apache.opendal.AsyncOperator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Auto-configuration for {@link ReactiveOpenDALTemplate} when Project Reactor is on the classpath.
 */
@AutoConfiguration(after = OpenDALAutoConfiguration.class)
@ConditionalOnClass({AsyncOperator.class, Mono.class, Flux.class})
@ConditionalOnProperty(prefix = "opendal", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OpenDALReactiveAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({AsyncOperator.class, OpenDALSerializerFactory.class})
    public ReactiveOpenDALTemplate reactiveOpenDALTemplate(
            AsyncOperator asyncOperator,
            OpenDALSerializerFactory serializerFactory,
            ObjectProvider<OpenDALOperatorRegistry> registryProvider) {
        return new ReactiveOpenDALTemplate(asyncOperator, serializerFactory, registryProvider.getIfAvailable());
    }
}
