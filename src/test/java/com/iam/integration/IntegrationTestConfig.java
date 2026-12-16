package com.iam.integration;

import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mail.javamail.JavaMailSender;

import static org.mockito.Mockito.mock;

@TestConfiguration
public class IntegrationTestConfig {

	@Bean
	@Primary
	MailProperties mailProperties() {
		MailProperties properties = new MailProperties();
		properties.setHost("localhost");
		properties.setPort(1025);
		properties.setUsername("integration-test@example.com");
		return properties;
	}

	@Bean
	@Primary
	JavaMailSender javaMailSender() {
		return mock(JavaMailSender.class);
	}
}
