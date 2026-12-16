package com.iam.mapper;

import com.iam.domain.DingTalkUserDepartment;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DingTalkUserDepartmentMapper {

	List<DingTalkUserDepartment> findByDingUserid(@Param("dingUserid") String dingUserid);

	List<DingTalkUserDepartment> findByDingUserids(@Param("dingUserids") List<String> dingUserids);

	List<DingTalkUserDepartment> findByDingDeptId(@Param("dingDeptId") Long dingDeptId);

	List<String> findUseridsByDingDeptId(@Param("dingDeptId") Long dingDeptId);

	int upsert(DingTalkUserDepartment row);

	int deleteByDingUserid(@Param("dingUserid") String dingUserid);

	int deleteMissingForUser(@Param("dingUserid") String dingUserid,
			@Param("dingDeptIds") List<Long> dingDeptIds);
}
