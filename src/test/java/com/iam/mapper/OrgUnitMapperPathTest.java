package com.iam.mapper;

import com.iam.domain.OrgUnit;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** OrgUnitMapper 的下级匹配是 default 方法：只匹配严格下级，且编码里的 LIKE 通配符要转义。 */
class OrgUnitMapperPathTest {

	private static final UUID TENANT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

	private final OrgUnitMapper mapper = mock(OrgUnitMapper.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));

	@Test
	void descendantPattern_matchesOnlyStrictChildrenBySlashBoundary() {
		assertThat(OrgUnitMapper.descendantPathPattern("/sales")).isEqualTo("/sales/%");
	}

	@Test
	void descendantPattern_escapesLikeWildcardsAndBackslash() {
		assertThat(OrgUnitMapper.descendantPathPattern("/a_b%c\\d")).isEqualTo("/a\\_b\\%c\\\\d/%");
	}

	@Test
	void findDescendants_queriesWithEscapedPattern() {
		OrgUnit child = new OrgUnit();
		when(mapper.findByPathLike(TENANT_ID, "/sales\\_cn/%")).thenReturn(List.of(child));

		assertThat(mapper.findDescendants(TENANT_ID, "/sales_cn")).containsExactly(child);
	}

	@Test
	void rebaseDescendants_passesPatternOldAndNewPathAndDepthDelta() {
		when(mapper.rebasePathPrefix(TENANT_ID, "/a\\%/%", "/a%", "/x/a%", 1)).thenReturn(3);

		assertThat(mapper.rebaseDescendants(TENANT_ID, "/a%", "/x/a%", 1)).isEqualTo(3);
		verify(mapper).rebasePathPrefix(TENANT_ID, "/a\\%/%", "/a%", "/x/a%", 1);
	}
}
