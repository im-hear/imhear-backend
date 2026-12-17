package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.VerificationDelivery;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.mail.*;

public class VerificationMailSender {
    private final MailSender sender;
    private final String from;

    public VerificationMailSender(MailSender sender, String from) {
        this.sender = sender;
        this.from = from;
    }

    public void send(VerificationDelivery delivery) {
        var mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(delivery.email());
        mail.setSubject("ImHear 이메일 인증");
        mail.setText(
                "ImHear 이메일 인증 코드입니다. 15분 안에 인증 화면에 입력해 주세요.\n\n" + delivery.token() + "\n\n요청하지 않았다면 이 메일을 무시해 주세요.");
        try {
            sender.send(mail);
        } catch (MailSendException | MailAuthenticationException error) {
            throw new BusinessException(MemberError.AUTH_SERVICE_UNAVAILABLE, error);
        }
    }
}
