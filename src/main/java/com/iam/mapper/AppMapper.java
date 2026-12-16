package com.iam.mapper;

import com.iam.domain.App;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface AppMapper {

	App findById(@Param("id") UUID id);

	App findByTenantIdAndCode(@Param("tenantId") UUID tenantId, @Param("code") String code);

	List<App> findByTenantId(@Param("tenantId") UUID tenantId);

	List<App> findEnabledByTenantId(@Param("tenantId") UUID tenantId);

	List<App> findAll();

	boolean existsByCode(@Param("code") String code);

	int insert(App app);

	int update(App app);

	int updateEnabled(@Param("id") UUID id, @Param("enabled") boolean enabled);
}
