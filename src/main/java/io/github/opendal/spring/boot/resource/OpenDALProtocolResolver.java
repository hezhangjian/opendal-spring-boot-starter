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

package io.github.opendal.spring.boot.resource;

import io.github.opendal.spring.boot.autoconfigure.OpenDALOperatorRegistry;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.opendal.Operator;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ResourceLoaderAware;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ProtocolResolver;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.lang.Nullable;

/**
 * Spring {@link ProtocolResolver} that resolves OpenDAL locations into {@link OpenDALResource} instances.
 *
 * <p>Supported URI conventions:</p>
 * <ul>
 *   <li>{@code opendal://path/to/file} &mdash; resolves against the default {@link Operator}.</li>
 *   <li>{@code opendal+<name>://path/to/file} &mdash; resolves against the named {@link Operator}
 *       registered under {@code opendal.operators.<name>} (RFC 3986 scheme-safe characters {@code [A-Za-z0-9.-]}).</li>
 * </ul>
 *
 * <p>Registered early via {@link BeanFactoryPostProcessor} and {@link ResourceLoaderAware} so that
 * {@code @Value("opendal://...") Resource} injections work out of the box without prematurely
 * initializing {@link OpenDALOperatorRegistry}.</p>
 */
public class OpenDALProtocolResolver implements ProtocolResolver, BeanFactoryPostProcessor, ResourceLoaderAware {

    public static final String DEFAULT_PREFIX = "opendal://";

    private static final Pattern NAMED_LOCATION_PATTERN =
            Pattern.compile("^opendal\\+([A-Za-z0-9][A-Za-z0-9.-]*)://(.*)$");

    @Nullable
    private volatile ConfigurableListableBeanFactory beanFactory;

    @Nullable
    private volatile OpenDALOperatorRegistry registry;

    public OpenDALProtocolResolver() {}

    public OpenDALProtocolResolver(OpenDALOperatorRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        this.beanFactory = beanFactory;
    }

    @Override
    public void setResourceLoader(ResourceLoader resourceLoader) {
        if (resourceLoader instanceof DefaultResourceLoader defaultResourceLoader) {
            defaultResourceLoader.addProtocolResolver(this);
        }
    }

    @Override
    @Nullable
    public Resource resolve(String location, ResourceLoader resourceLoader) {
        if (location == null) {
            return null;
        }

        if (location.startsWith(DEFAULT_PREFIX)) {
            String path = location.substring(DEFAULT_PREFIX.length());
            Operator operator = getRegistry().getDefaultOperator();
            return new OpenDALResource(operator, path);
        }

        Matcher matcher = NAMED_LOCATION_PATTERN.matcher(location);
        if (matcher.matches()) {
            String operatorName = matcher.group(1);
            String path = matcher.group(2);
            Operator operator = getRegistry().getOperator(operatorName);
            return new OpenDALResource(operator, path, operatorName);
        }

        return null;
    }

    private OpenDALOperatorRegistry getRegistry() {
        OpenDALOperatorRegistry current = this.registry;
        if (current != null) {
            return current;
        }
        ConfigurableListableBeanFactory factory = this.beanFactory;
        if (factory == null) {
            throw new IllegalStateException(
                    "OpenDALProtocolResolver is not bound to a BeanFactory or OpenDALOperatorRegistry.");
        }
        OpenDALOperatorRegistry resolved = factory.getBean(OpenDALOperatorRegistry.class);
        this.registry = resolved;
        return resolved;
    }
}
