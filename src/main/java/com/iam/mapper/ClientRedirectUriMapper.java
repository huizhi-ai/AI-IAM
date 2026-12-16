package com.iam.mapper;

import com.iam.domain.ClientRedirectUri;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface ClientRedirectUriMapper {

	List<ClientRedirectUri> findByClientId(@Param("clientId") UUID clientId);

	int insert(ClientRedirectUri redirectUri);

	int deleteByClientId(@Param("clientId") UUID clientId);

	int delete(@Param("id") UUID id);
}
