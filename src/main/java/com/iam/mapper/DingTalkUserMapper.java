package com.iam.mapper;

import com.iam.domain.DingTalkUser;
import com.iam.dto.DingTalkUserQuery;
import com.iam.dto.DingTalkUserUpdate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DingTalkUserMapper {

	List<DingTalkUser> selectByQuery(DingTalkUserQuery query);

	long countByQuery(DingTalkUserQuery query);

	int insert(DingTalkUser row);

	int updateByQuery(DingTalkUserUpdate update);

	int disableMissing(@Param("activeDingUserids") List<String> activeDingUserids,
			@Param("remark") String remark);
}
