package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import com.iam.domain.SsoState;
import com.iam.mapper.SsoStateMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SsoStateServiceTest {

	@Mock
	private SsoStateMapper ssoStateMapper;

	private SsoStateService ssoStateService;

	@BeforeEach
	void setUp() {
		IamProperties properties = new IamProperties();
		properties.setSsoStateTtlMinutes(10);
		ssoStateService = new SsoStateService(ssoStateMapper, properties);
	}

	@Test
	void save_persistsExpiringState() {
		ssoStateService.save("abc", "FXIAOKE");
		ArgumentCaptor<SsoState> captor = ArgumentCaptor.forClass(SsoState.class);
		verify(ssoStateMapper).insert(captor.capture());
		assertThat(captor.getValue().getState()).isEqualTo("abc");
		assertThat(captor.getValue().getProvider()).isEqualTo("FXIAOKE");
		assertThat(captor.getValue().getExpiresAt()).isAfter(captor.getValue().getExpiresAt().minusMinutes(11));
	}

	@Test
	void consume_rejectsMissingOrReusedState() {
		when(ssoStateMapper.consume(eq("abc"), any())).thenReturn(0);
		assertThatThrownBy(() -> ssoStateService.consume("abc", "FXIAOKE"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("SSO state");
	}

	@Test
	void consume_rejectsProviderMismatch() {
		when(ssoStateMapper.consume(eq("abc"), any())).thenReturn(1);
		SsoState row = new SsoState();
		row.setProvider("DINGTALK");
		when(ssoStateMapper.findByState("abc")).thenReturn(row);
		assertThatThrownBy(() -> ssoStateService.consume("abc", "FXIAOKE"))
				.hasMessageContaining("不匹配");
	}
}
