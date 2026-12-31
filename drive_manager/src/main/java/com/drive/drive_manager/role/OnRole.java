package com.drive.drive_manager.role;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Arrays;
import java.util.Map;

/** Made only in the copies of the server with one of these roles ({@link ServerRole}). */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Conditional(OnRole.Matches.class)
public @interface OnRole {

    ServerRole[] value();

    class Matches implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            Map<String, Object> wanted = metadata.getAnnotationAttributes(OnRole.class.getName());
            return wanted == null || Arrays.asList((ServerRole[]) wanted.get("value")).contains(ServerRole.of(context.getEnvironment()));
        }
    }
}
