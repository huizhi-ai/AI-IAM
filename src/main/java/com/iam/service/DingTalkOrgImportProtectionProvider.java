package com.iam.service;

import com.iam.mapper.DingTalkOrgImportMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** 正式表映射跳过管理台导入的受保护部门（dingtalk_org_import_units.protected = true）。 */
@Component
@RequiredArgsConstructor
public class DingTalkOrgImportProtectionProvider implements DingTalkOrgUnitProtection {

	private final DingTalkOrgImportMapper mapper;

	@Override
	public Set<UUID> protectedOrgUnitIds(UUID tenantId) {
		return new HashSet<>(mapper.findProtectedUnitIds(tenantId));
	}
}
