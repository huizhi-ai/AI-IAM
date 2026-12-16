package com.iam.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记内部接口所需的最小内部调用作用域（如 {@code internal.auth.verify}、{@code internal.org.read}）。
 * 由 {@link InternalApiKeyInterceptor} 在分域密钥启用时强制校验；兼容旧版单一 {@code IAM_INTERNAL_API_KEY}。
 */
@Target({ ElementType.TYPE, ElementType.METHOD })
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireInternalScope {

	String[] value();
}
