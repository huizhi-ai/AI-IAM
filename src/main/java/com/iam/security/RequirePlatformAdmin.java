package com.iam.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记 Controller 类或方法仅允许平台超级管理员（{@code platform.admin}）调用。
 * 方法级注解优先于类级；由 {@link AdminAuthorizationInterceptor} 在进入 Controller 前统一校验。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePlatformAdmin {
}
