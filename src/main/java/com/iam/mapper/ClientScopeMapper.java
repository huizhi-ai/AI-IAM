package com.iam.mapper;

import com.iam.domain.ClientScope;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface ClientScopeMapper {

	List<ClientScope> findByClientId(@Param("clientId") UUID clientId);

	int insert(ClientScope clientScope);

	int delete(@Param("clientId") UUID clientId, @Param("permissionId") UUID permissionId);

	int deleteByClientId(@Param("clientId") UUID clientId);
}
