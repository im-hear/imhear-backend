package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.config.*;
import com.imhear.backend.domain.member.domain.PasskeyState;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import jakarta.mail.MessagingException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.*;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.*;
import org.springframework.web.util.HtmlUtils;

public class PasskeyMailSender {
    private final JavaMailSender sender;
    private final MemberSettings mail;
    private final PasskeySettings settings;
    private final String template;
    private final ByteArrayResource logo;

    public PasskeyMailSender(JavaMailSender sender, MemberSettings mail, PasskeySettings settings) {
        this.sender = sender;
        this.mail = mail;
        this.settings = settings;
        try {
            template =
                    new ClassPathResource("mail/member/passkey-email.html").getContentAsString(StandardCharsets.UTF_8);
            logo = new ByteArrayResource(new ClassPathResource("mail/member/imhear-logo.png").getContentAsByteArray());
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot load passkey email resources", error);
        }
    }

    public void confirmation(String email, String token, PasskeyState.Kind purpose) {
        String url = settings.frontendUrl() + "/auth/confirm#token=" + token;
        String action =
                switch (purpose) {
                    case MAIL_SIGNUP -> "가입을 위한 이메일 확인";
                    case MAIL_PASSWORD_RESET -> "비밀번호 재설정을 위한 이메일 확인";
                    case MAIL_RECOVER -> "간편인증 복구를 위한 이메일 확인";
                    default -> throw new IllegalArgumentException("Unsupported email purpose");
                };
        try {
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_RELATED, "UTF-8");
            helper.setFrom(mail.mailFrom());
            helper.setTo(email);
            helper.setSubject("[ImHear] " + action);
            helper.setText(
                    "I'm Hear\n\n" + action + "\n\n아래 링크를 열고 '이메일 확인'을 눌러 주세요.\n" + url
                            + "\n\n15분 동안 사용할 수 있어요. 요청하지 않았다면 이 메일을 무시해 주세요.",
                    template.replace("{{action}}", action)
                            .replace("{{verificationUrl}}", HtmlUtils.htmlEscape(url, "UTF-8")));
            helper.addInline("imhear-logo", logo, "image/png");
            sender.send(message);
        } catch (MessagingException | MailException error) {
            throw new BusinessException(MemberError.AUTH_SERVICE_UNAVAILABLE, error);
        }
    }
}
