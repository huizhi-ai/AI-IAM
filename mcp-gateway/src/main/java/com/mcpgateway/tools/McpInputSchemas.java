package com.mcpgateway.tools;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mcpgateway.common.BusinessException;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.List;

/**
 * 从入参 record 生成 MCP tools/list 的 inputSchema 子集：type / properties / required / description。
 * 不输出 $schema、$defs、title，避免部分模型客户端拒收。
 */
public final class McpInputSchemas {

	private McpInputSchemas() {
	}

	public static ObjectNode schema(Class<?> type, ObjectMapper mapper) {
		if (!type.isRecord()) {
			throw new IllegalArgumentException("MCP inputType must be a record: " + type.getName());
		}
		ObjectNode root = mapper.createObjectNode();
		root.put("type", "object");
		ObjectNode properties = root.putObject("properties");
		ArrayNode required = mapper.createArrayNode();
		for (RecordComponent component : type.getRecordComponents()) {
			ObjectNode property = properties.putObject(component.getName());
			property.put("type", jsonType(component.getType()));
			writeArrayItems(property, component);
			McpParam param = component.getAnnotation(McpParam.class);
			if (param != null && !param.description().isBlank()) {
				property.put("description", param.description());
			}
			if (param != null && param.required()) {
				required.add(component.getName());
			}
		}
		if (!required.isEmpty()) {
			root.set("required", required);
		}
		return root;
	}

	public static <T> T bind(JsonNode arguments, Class<T> type, ObjectMapper mapper) {
		JsonNode source = arguments == null || arguments.isNull() || arguments.isMissingNode()
				? mapper.createObjectNode()
				: arguments;
		if (!source.isObject()) {
			throw BusinessException.badRequest("arguments must be an object");
		}
		for (RecordComponent component : type.getRecordComponents()) {
			McpParam param = component.getAnnotation(McpParam.class);
			if (param == null || !param.required()) {
				continue;
			}
			JsonNode value = source.get(component.getName());
			if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
				throw BusinessException.badRequest(component.getName() + " is required");
			}
		}
		try {
			return mapper.readerFor(type)
					.without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
					.readValue(source);
		}
		catch (BusinessException ex) {
			throw ex;
		}
		catch (Exception ex) {
			throw BusinessException.badRequest("Invalid arguments: " + ex.getMessage());
		}
	}

	private static void writeArrayItems(ObjectNode property, RecordComponent component) {
		if (!List.class.isAssignableFrom(component.getType())) {
			return;
		}
		Type generic = component.getGenericType();
		if (generic instanceof ParameterizedType parameterized
				&& parameterized.getActualTypeArguments()[0] instanceof Class<?> item) {
			property.putObject("items").put("type", jsonType(item));
		}
	}

	private static String jsonType(Class<?> type) {
		if (type == String.class) {
			return "string";
		}
		if (type == Integer.class || type == int.class || type == Long.class || type == long.class) {
			return "integer";
		}
		if (type == Boolean.class || type == boolean.class) {
			return "boolean";
		}
		if (type == Double.class || type == double.class || type == Float.class || type == float.class) {
			return "number";
		}
		if (List.class.isAssignableFrom(type)) {
			return "array";
		}
		throw new IllegalArgumentException("unsupported MCP schema type: " + type.getName());
	}
}
