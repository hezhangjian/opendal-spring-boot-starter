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

import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Matches when a default OpenDAL operator is configured via either {@code opendal.scheme}
 * or {@code opendal.default-operator} (with full Spring Boot relaxed binding support).
 */
class OnDefaultOperatorConfiguredCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Binder binder = Binder.get(context.getEnvironment());
        ConditionMessage.Builder message = ConditionMessage.forCondition("OpenDAL Default Operator");

        String scheme = binder.bind("opendal.scheme", String.class).orElse(null);
        if (StringUtils.hasText(scheme)) {
            return ConditionOutcome.match(message.found("property").items("opendal.scheme"));
        }

        String defaultOperator =
                binder.bind("opendal.default-operator", String.class).orElse(null);
        if (StringUtils.hasText(defaultOperator)) {
            return ConditionOutcome.match(message.found("property").items("opendal.default-operator"));
        }

        return ConditionOutcome.noMatch(
                message.didNotFind("property").items("opendal.scheme", "opendal.default-operator"));
    }
}
