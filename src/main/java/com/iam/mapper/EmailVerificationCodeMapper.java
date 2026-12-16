package com.iam.mapper;

import com.iam.domain.EmailVerificationCode;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface EmailVerificationCodeMapper {

	EmailVerificationCode findByEmailAndPurpose(@Param("email") String email, @Param("purpose") String purpose);

	int upsert(EmailVerificationCode row);

	int deleteByEmailAndPurpose(@Param("email") String email, @Param("purpose") String purpose);

	int incrementFailedAttempts(@Param("email") String email, @Param("purpose") String purpose);
}
