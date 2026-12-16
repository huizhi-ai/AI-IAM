package com.iam;

import com.iam.config.DingTalkProperties;
import com.iam.config.FxiaokeProperties;
import com.iam.config.IamProperties;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan("com.iam.mapper")
@EnableConfigurationProperties({IamProperties.class, FxiaokeProperties.class, DingTalkProperties.class})
@EnableScheduling
public class IamApplication {

	public static void main(String[] args) {
		SpringApplication.run(IamApplication.class, args);
	}
}
