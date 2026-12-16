package com.iam.mapper;

import com.iam.domain.Client;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface ClientMapper {

	Client findById(@Param("id") UUID id);

	Client findByTenantIdAndClientId(@Param("tenantId") UUID tenantId,
			@Param("clientId") String clientId);

	Client findEnabledByClientId(@Param("clientId") String clientId);

	List<Client> findByTenantId(@Param("tenantId") UUID tenantId);

	int insert(Client client);

	int update(Client client);
}
