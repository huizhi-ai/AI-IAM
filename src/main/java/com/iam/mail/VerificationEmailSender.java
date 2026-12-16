package com.iam.mail;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class VerificationEmailSender {

	private final JavaMailSender mailSender;
	private final MailProperties mailProperties;
	private final IamProperties iamProperties;

	public void sendVerificationCode(String toEmail, String code) {
		ensureMailConfigured();
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(mailProperties.getUsername());
		message.setTo(toEmail);
		message.setSubject(iamProperties.getVerification().getMailSubject());
		message.setText("""
				Email verification code

				Code: %s
				Expires in: %d minutes

				Do not share this code with anyone.
				If you did not request this, please ignore this email.
				""".formatted(code, iamProperties.getVerification().getCodeTtlMinutes()));
		mailSender.send(message);
	}

	private void ensureMailConfigured() {
		if (!StringUtils.hasText(mailProperties.getUsername())) {
			throw BusinessException.badRequest(ErrorCodes.MAIL_NOT_CONFIGURED, "Mail service is not configured");
		}
	}
}
