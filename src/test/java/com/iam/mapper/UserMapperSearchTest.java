package com.iam.mapper;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** 旧的 search/count 签名保持不变，内部转到带部门筛选的语句，部门条件为空。 */
class UserMapperSearchTest {

	private final UserMapper mapper = mock(UserMapper.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));

	@Test
	void legacySearchAndCount_delegateWithoutOrgFilter() {
		when(mapper.searchFiltered(null, "kw", null, null, 20, 10)).thenReturn(List.of());
		when(mapper.countFiltered(null, "kw", null, null)).thenReturn(7L);

		assertThat(mapper.search(null, "kw", 20, 10)).isEmpty();
		assertThat(mapper.count(null, "kw")).isEqualTo(7L);
		verify(mapper).searchFiltered(null, "kw", null, null, 20, 10);
		verify(mapper).countFiltered(null, "kw", null, null);
	}
}
