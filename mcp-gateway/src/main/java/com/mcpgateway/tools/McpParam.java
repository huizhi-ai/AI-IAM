package com.mcpgateway.tools;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** MCP 入参字段。required 写入 inputSchema.required；description 写入 properties。 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface McpParam {

	String description() default "";

	boolean required() default false;
}
