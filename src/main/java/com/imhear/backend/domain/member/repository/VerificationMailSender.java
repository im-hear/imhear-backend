package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.VerificationDelivery;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import jakarta.mail.MessagingException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.*;
import org.springframework.mail.*;
import org.springframework.mail.javamail.*;
import org.springframework.web.util.HtmlUtils;

public class VerificationMailSender {
    private final JavaMailSender sender;
    private final String from;
    private final String template;
    private final ByteArrayResource logo;

    public VerificationMailSender(JavaMailSender sender, String from) {
        this.sender = sender;
        this.from = from;
        try {
            template = new ClassPathResource("mail/member/email-verification.html")
                    .getContentAsString(StandardCharsets.UTF_8);
            logo = new ByteArrayResource(new ClassPathResource("mail/member/imhear-logo.png").getContentAsByteArray());
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot load member verification email resources", error);
        }
    }

    public void send(VerificationDelivery delivery) {
        try {
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_RELATED, "UTF-8");
            helper.setFrom(from);
            helper.setTo(delivery.email());
            helper.setSubject("[ImHear] 이메일 인증을 완료해 주세요");
            helper.setText(
                    plainText(delivery.token()),
                    template.replace("{{verificationCode}}", HtmlUtils.htmlEscape(delivery.token(), "UTF-8")));
            // 외부 이미지 요청 없이 로고를 표시하고 텍스트 대안으로 이미지 차단·화면읽기에 대응한다.
            helper.addInline("imhear-logo", logo, "image/png");
            sender.send(message);
        } catch (MessagingException | MailException error) {
            throw new BusinessException(MemberError.AUTH_SERVICE_UNAVAILABLE, error);
        }
    }

    private static String plainText(String token) {
        return """
                I'm Hear

                이메일을 인증해 주세요
                아래 인증 코드를 복사해 가입 중인 화면에 입력해 주세요.

                %s

                발송 후 15분 동안 사용할 수 있어요.
                회원가입을 진행한 브라우저에서 인증해 주세요.

                인증 코드는 다른 사람에게 공유하지 마세요.
                가입을 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                """
                .formatted(token);
    }
}
