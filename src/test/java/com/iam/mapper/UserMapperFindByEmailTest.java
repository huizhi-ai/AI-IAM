package com.iam.mapper;

import com.iam.common.AmbiguousEmailException;
import com.iam.domain.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** UserMapper.findByEmail 是 default 方法：规范化入参、走 LOWER(email) 查询、多行时报错。 */
class UserMapperFindByEmailTest {

	private final UserMapper mapper = mock(UserMapper.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));

	private static User user(String email) {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail(email);
		user.setStatus("ACTIVE");
		return user;
	}

	@Test
	void normalizesInput_andReturnsSingleMatch() {
		User legacy = user("Alex@Example.com");
		when(mapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(legacy));

		assertThat(mapper.findByEmail("  ALEX@example.com ")).isSameAs(legacy);
		verify(mapper).findAllByEmailIgnoreCase("alex@example.com");
	}

	@Test
	void noMatch_returnsNull() {
		when(mapper.findAllByEmailIgnoreCase("nobody@example.com")).thenReturn(List.of());

		assertThat(mapper.findByEmail("Nobody@Example.com")).isNull();
	}

	@Test
	void blank_returnsNull_withoutQuery() {
		assertThat(mapper.findByEmail(null)).isNull();
		assertThat(mapper.findByEmail("  ")).isNull();
		verify(mapper, never()).findAllByEmailIgnoreCase(anyString());
	}

	@Test
	void multipleCaseVariants_throwAmbiguous_neverPickOne() {
		User a = user("dup@example.com");
		User b = user("DUP@example.com");
		when(mapper.findAllByEmailIgnoreCase("dup@example.com")).thenReturn(List.of(a, b));

		assertThatThrownBy(() -> mapper.findByEmail("Dup@Example.com"))
				.isInstanceOf(AmbiguousEmailException.class)
				.hasMessage(AmbiguousEmailException.DEFAULT_MESSAGE)
				.satisfies(ex -> {
					AmbiguousEmailException ambiguous = (AmbiguousEmailException) ex;
					assertThat(ambiguous.getNormalizedEmail()).isEqualTo("dup@example.com");
					assertThat(ambiguous.getMatches()).containsExactly(a, b);
					assertThat(ambiguous.describeMatches()).contains(a.getId().toString(), b.getId().toString(),
							"DUP@example.com", "status=ACTIVE");
				});
	}
}
