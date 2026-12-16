package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import com.iam.domain.SsoState;
import com.iam.mapper.SsoStateMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;

/** 纷享/钉钉 OAuth state 一次性校验，防止回调 CSRF。 */
@Service
@RequiredArgsConstructor
public class SsoStateService {

	private final SsoStateMapper ssoStateMapper;
	private final IamProperties iamProperties;

	public void save(String state, String provider) {
		SsoState row = new SsoState();
		row.setState(state);
		row.setProvider(provider);
		row.setExpiresAt(OffsetDateTime.now().plusMinutes(iamProperties.getSsoStateTtlMinutes()));
		ssoStateMapper.insert(row);
	}

	public void consume(String state, String provider) {
		if (!StringUtils.hasText(state)) {
			throw BusinessException.badRequest("缺少 SSO state");
		}
		int updated = ssoStateMapper.consume(state.trim(), OffsetDateTime.now());
		if (updated != 1) {
			throw BusinessException.badRequest("SSO state 无效或已使用");
		}
		SsoState row = ssoStateMapper.findByState(state.trim());
		if (row == null || !provider.equals(row.getProvider())) {
			throw BusinessException.badRequest("SSO state 与 IdP 不匹配");
		}
	}
}
