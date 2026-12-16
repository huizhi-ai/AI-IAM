package com.iam.mapper;

import com.iam.domain.DingTalkDepartment;
import com.iam.dto.DingTalkDepartmentQuery;
import com.iam.dto.DingTalkDepartmentUpdate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DingTalkDepartmentMapper {

	List<DingTalkDepartment> selectByQuery(DingTalkDepartmentQuery query);

	long countByQuery(DingTalkDepartmentQuery query);

	int insert(DingTalkDepartment row);

	int updateByQuery(DingTalkDepartmentUpdate update);

	int disableMissing(@Param("activeDingDeptIds") List<Long> activeDingDeptIds,
			@Param("remark") String remark);
}
