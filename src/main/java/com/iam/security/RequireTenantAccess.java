package com.iam.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记 Controller 类或方法要求具备目标租户的管理权限（{@code platform.admin} 或该租户的 {@code tenant.admin}）。
 * 默认从 URL 路径变量 {@code {tenantId}} 中提取租户 ID，可通过 {@link #pathVariable()} 指定变量名（如 {@code id}）。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireTenantAccess {

	/** URL 路径变量名，默认 {@code tenantId}。 */
	String pathVariable() default "tenantId";
}
