package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.member.domain.VerificationDelivery;
import com.imhear.backend.domain.member.repository.VerificationMailSender;
import com.imhear.backend.global.error.BusinessException;
import jakarta.mail.*;
import jakarta.mail.internet.MimeMessage;
import java.io.InputStream;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

class VerificationMailSenderTests {
    @Test
    void sendsAccessibleUtf8AlternativesAndAnEmbeddedLogoWithoutRemoteImages() throws Exception {
        var sender = mailSender();
        var token = "A".repeat(43);
        new VerificationMailSender(sender, "no-reply@imhear.local")
                .send(new VerificationDelivery("member@example.com", token));
        var captured = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(captured.capture());
        var message = captured.getValue();
        message.saveChanges();

        assertThat(message.getSubject()).isEqualTo("[ImHear] 이메일 인증을 완료해 주세요");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("member@example.com");
        var parts = leaves(message);
        var text = part(parts, "text/plain");
        var html = part(parts, "text/html");
        assertThat(text.getContentType()).containsIgnoringCase("charset=UTF-8");
        assertThat(text.getContent().toString()).contains("\n" + token + "\n", "15분", "브라우저", "요청하지 않았다면");
        assertThat(html.getContent().toString())
                .contains("lang=\"ko\"", "alt=\"I'm Hear\"", "cid:imhear-logo", token, "15분")
                .doesNotContain("{{verificationCode}}", "src=\"http", "<script", "<form");
        var image = part(parts, "image/png");
        assertThat(image.getDisposition()).isEqualTo(Part.INLINE);
        assertThat(image.getHeader("Content-ID")).containsExactly("<imhear-logo>");
        try (InputStream input = image.getInputStream()) {
            assertThat(input.readNBytes(8))
                    .containsExactly(
                            (byte) 137, (byte) 80, (byte) 78, (byte) 71, (byte) 13, (byte) 10, (byte) 26, (byte) 10);
        }
    }

    @Test
    void treatsVerificationCodeAsTextInsteadOfHtml() throws Exception {
        var sender = mailSender();
        new VerificationMailSender(sender, "no-reply@imhear.local")
                .send(new VerificationDelivery("member@example.com", "<img src=x>&\""));
        var captured = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(captured.capture());
        captured.getValue().saveChanges();
        String html =
                part(leaves(captured.getValue()), "text/html").getContent().toString();
        assertThat(html).contains("&lt;img src=x&gt;&amp;&quot;").doesNotContain("<img src=x>");
    }

    @Test
    void preservesSmtpFailureWithoutPuttingTheCodeInTheExceptionMessage() {
        var sender = mailSender();
        var failure = new MailSendException("SMTP unavailable");
        doThrow(failure).when(sender).send(any(MimeMessage.class));
        var mail = new VerificationMailSender(sender, "no-reply@imhear.local");
        assertThatThrownBy(() -> mail.send(new VerificationDelivery("member@example.com", "A".repeat(43))))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.code()).isEqualTo("AUTH_SERVICE_UNAVAILABLE");
                    assertThat(error.getCause()).isSameAs(failure);
                    assertThat(error.getMessage()).doesNotContain("A".repeat(43), "member@example.com");
                });
    }

    private static JavaMailSender mailSender() {
        var sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(ignored -> new MimeMessage(Session.getInstance(new Properties())));
        return sender;
    }

    private static List<Part> leaves(Part part) throws Exception {
        if (part.getContent() instanceof Multipart multipart) {
            var result = new ArrayList<Part>();
            for (int i = 0; i < multipart.getCount(); i++) {
                result.addAll(leaves(multipart.getBodyPart(i)));
            }
            return result;
        }
        return List.of(part);
    }

    private static Part part(List<Part> parts, String type) throws Exception {
        for (var candidate : parts) {
            if (candidate.isMimeType(type)) {
                return candidate;
            }
        }
        throw new AssertionError("Missing MIME part: " + type);
    }
}
