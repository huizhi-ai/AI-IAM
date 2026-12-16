package com.mcpgateway.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mcpgateway.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpInputSchemasTest {

	private final ObjectMapper mapper = new ObjectMapper();

	record Sample(
			@McpParam(description = "Desk batch id", required = true) String batchId,
			@McpParam(description = "Page number, default 1") Integer page,
			@McpParam(description = "Site ids") List<Integer> crawlSites) {
	}

	@Test
	void schema_isMcpSubsetWithoutIndustrialMetadata() {
		ObjectNode schema = McpInputSchemas.schema(Sample.class, mapper);
		assertThat(schema.get("type").asText()).isEqualTo("object");
		assertThat(schema.has("$schema")).isFalse();
		assertThat(schema.has("$defs")).isFalse();
		assertThat(schema.has("definitions")).isFalse();
		assertThat(schema.has("title")).isFalse();
		assertThat(schema.has("additionalProperties")).isFalse();
		assertThat(schema.path("required").toString()).contains("batchId").doesNotContain("page");
		assertThat(schema.path("properties").path("batchId").path("type").asText()).isEqualTo("string");
		assertThat(schema.path("properties").path("batchId").path("description").asText())
				.isEqualTo("Desk batch id");
		assertThat(schema.path("properties").path("page").path("type").asText()).isEqualTo("integer");
		assertThat(schema.path("properties").path("crawlSites").path("type").asText()).isEqualTo("array");
		assertThat(schema.path("properties").path("crawlSites").path("items").path("type").asText())
				.isEqualTo("integer");
	}

	@Test
	void schema_emptyRecord_hasObjectTypeAndEmptyProperties() {
		ObjectNode schema = McpInputSchemas.schema(EmptyArgs.class, mapper);
		assertThat(schema.get("type").asText()).isEqualTo("object");
		assertThat(schema.path("properties").isObject()).isTrue();
		assertThat(schema.path("properties").size()).isZero();
		assertThat(schema.has("required")).isFalse();
	}

	@Test
	void bind_requiresAnnotatedFields() throws Exception {
		assertThatThrownBy(() -> McpInputSchemas.bind(mapper.createObjectNode(), Sample.class, mapper))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("batchId");
		assertThatThrownBy(() -> McpInputSchemas.bind(mapper.readTree("{\"batchId\":\"  \"}"), Sample.class, mapper))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("batchId");
	}

	@Test
	void bind_ignoresUnknownFieldsAndDefaultsOptionals() throws Exception {
		Sample sample = McpInputSchemas.bind(
				mapper.readTree("{\"batchId\":\"b-1\",\"extra\":true}"), Sample.class, mapper);
		assertThat(sample.batchId()).isEqualTo("b-1");
		assertThat(sample.page()).isNull();
		assertThat(sample.crawlSites()).isNull();
	}

	@Test
	void bind_treatsMissingArgumentsAsEmptyObject() {
		assertThatThrownBy(() -> McpInputSchemas.bind(null, Sample.class, mapper))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("batchId");
		EmptyArgs empty = McpInputSchemas.bind(null, EmptyArgs.class, mapper);
		assertThat(empty).isNotNull();
	}
}
