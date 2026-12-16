package com.iam.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记 Controller 类或方法只允许「IAM 管理台管理员」调用：平台超级管理员（{@code platform.admin}），
 * 或在任一租户持有 {@code tenant.admin} 的用户。用于没有 {@code {tenantId}} 路径变量、
 * 由 service 层再按目标租户细查的管理台接口（如 {@code /api/v1/users}、{@code GET /api/v1/tenants}）。
 * <p>
 * 优先级低于 {@link RequirePlatformAdmin} 与 {@link RequireTenantAccess}：同一层级同时标注时取更严格的那个；
 * 方法级注解仍优先于类级注解。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireConsoleAdmin {
}
