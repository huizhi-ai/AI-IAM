package com.iam.client.dingtalk;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class DingTalkUserListPage {

	private boolean hasMore;
	private long nextCursor;
	private List<DingTalkOrgUserInfo> users = new ArrayList<>();
}
