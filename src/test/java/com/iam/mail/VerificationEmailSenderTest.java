package com.iam.mail;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VerificationEmailSenderTest {

	@Mock
	private JavaMailSender mailSender;
	@Mock
	private MailProperties mailProperties;
	@Mock
	private IamProperties iamProperties;

	@InjectMocks
	private VerificationEmailSender sender;

	@Test
	void sendVerificationCode_throwsWhenMailNotConfigured() {
		org.mockito.Mockito.when(mailProperties.getUsername()).thenReturn("");

		assertThatThrownBy(() -> sender.sendVerificationCode("user@example.com", "123456"))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.MAIL_NOT_CONFIGURED));
	}

	@Test
	void sendVerificationCode_sendsEnglishMessage() {
		IamProperties.Verification verification = new IamProperties.Verification();
		verification.setMailSubject("[IAM] Email verification code");
		verification.setCodeTtlMinutes(10);
		org.mockito.Mockito.when(iamProperties.getVerification()).thenReturn(verification);
		org.mockito.Mockito.when(mailProperties.getUsername()).thenReturn("noreply@example.com");

		sender.sendVerificationCode("user@example.com", "123456");

		ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mailSender).send(captor.capture());
		SimpleMailMessage message = captor.getValue();
		assertThat(message.getTo()).containsExactly("user@example.com");
		assertThat(message.getSubject()).isEqualTo("[IAM] Email verification code");
		assertThat(message.getText()).contains("123456").contains("Email verification code");
	}
}
