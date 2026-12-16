package com.iam.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkOrgUserInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DingTalkClientParseTest {

	private final ObjectMapper json = new ObjectMapper();

	private JsonNode node(String text) throws Exception {
		return json.readTree(text);
	}

	@Test
	void parseUser_readsLeaderManagerAndLeaderInDept_userGetShape() throws Exception {
		DingTalkOrgUserInfo info = DingTalkClient.parseUser(node("""
				{"userid":"u-1","unionid":"union-1","name":"张三","email":"zs@example.com",
				 "dept_id_list":[1,10],"leader":true,"manager_userid":" boss-1 ",
				 "leader_in_dept":[{"dept_id":10,"leader":true},{"dept_id":1,"leader":false}]}
				"""));

		assertThat(info.getUserid()).isEqualTo("u-1");
		assertThat(info.getUnionId()).isEqualTo("union-1");
		assertThat(info.getLeader()).isTrue();
		assertThat(info.getManagerUserid()).isEqualTo("boss-1");
		assertThat(info.getDeptIdList()).containsExactly(1L, 10L);
		assertThat(info.getLeaderDeptIdList()).containsExactly(10L);
	}

	@Test
	void parseUser_missingLeaderAndManagerStayNull() throws Exception {
		DingTalkOrgUserInfo info = DingTalkClient.parseUser(node("""
				{"userid":"u-2","name":"李四","leader":null,"manager_userid":""}
				"""));

		assertThat(info.getLeader()).isNull();
		assertThat(info.getManagerUserid()).isNull();
		assertThat(info.getLeaderDeptIdList()).isEmpty();
	}

	@Test
	void parseUser_leaderFalseIsKept() throws Exception {
		DingTalkOrgUserInfo info = DingTalkClient.parseUser(node("{\"userid\":\"u-3\",\"leader\":false}"));
		assertThat(info.getLeader()).isFalse();
	}

	@Test
	void parseDept_readsManagerListInOrderAndDedupes() throws Exception {
		DingTalkDeptInfo info = DingTalkClient.parseDept(node("""
				{"dept_id":10,"parent_id":1,"name":"研发部","order":3,
				 "dept_manager_userid_list":["m-2"," m-1 ","m-2",""],"org_dept_owner":"owner-x"}
				"""));

		assertThat(info.getDeptId()).isEqualTo(10L);
		assertThat(info.getParentId()).isEqualTo(1L);
		assertThat(info.getManagerUserids()).containsExactly("m-2", "m-1");
	}

	@Test
	void parseDept_withoutManagerFieldIsUnknown() throws Exception {
		DingTalkDeptInfo info = DingTalkClient.parseDept(node("{\"dept_id\":10,\"parent_id\":1,\"name\":\"研发部\"}"));
		assertThat(info.getManagerUserids()).isNull();
	}

	@Test
	void parseDept_emptyManagerListIsEmpty() throws Exception {
		DingTalkDeptInfo info = DingTalkClient.parseDept(node("{\"dept_id\":10,\"dept_manager_userid_list\":[]}"));
		assertThat(info.getManagerUserids()).isEmpty();
	}
}
