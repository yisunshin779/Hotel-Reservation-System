package com.Hotel.Module_TaiKhoan.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Builds and sends e-mails. Called only by the notification dispatcher, outside business
 * transactions; business flows queue requests in an outbox instead of sending directly.
 */
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Value("${hotel.mail.from:}")
    private String fromEmail;
    @Value("${hotel.mail.resend-api-key:}")
    private String resendApiKey;
    @Value("${hotel.mail.resend-url:https://api.resend.com/emails}")
    private String resendUrl;
    @Value("${app.public-base-url}")
    private String publicBaseUrl;
    @Value("${app.frontend-base-url}")
    private String frontendBaseUrl;

    public EmailService(JavaMailSender mailSender, ObjectMapper json) {
        this.mailSender = mailSender;
        this.json = json;
    }

    public void sendVerificationEmail(String toEmail, String token) {
        String verificationUrl = UriComponentsBuilder.fromHttpUrl(publicBaseUrl)
                .pathSegment("api", "v1", "auth", "verify")
                .queryParam("token", token).build().encode().toUriString();
        send(toEmail, "Xác thực tài khoản hệ thống khách sạn",
                "Chào mừng bạn gia nhập hệ thống. Vui lòng click vào đường dẫn sau để kích hoạt tài khoản:\n\n"
                + verificationUrl);
    }

    public void sendResetPasswordEmail(String toEmail, String token, long validMinutes) {
        // Trỏ về trang nhập mật khẩu mới của Frontend
        String resetUrl = UriComponentsBuilder.fromHttpUrl(frontendBaseUrl)
                .pathSegment("reset-password")
                .queryParam("token", token).build().encode().toUriString();
        send(toEmail, "Yêu cầu đặt lại mật khẩu - Hệ thống Khách sạn",
                "Bạn vừa yêu cầu đặt lại mật khẩu. Vui lòng truy cập đường dẫn sau (có hiệu lực trong "
                + validMinutes + " phút):\n\n" + resetUrl
                + "\n\nNếu bạn không thực hiện yêu cầu này, hãy bỏ qua email này.");
    }

    public void sendPasswordChangedEmail(String toEmail) {
        send(toEmail, "Mật khẩu đã được thay đổi - Hệ thống Khách sạn",
                "Mật khẩu tài khoản của bạn vừa được đặt lại. Các phiên đăng nhập trước đó đã bị hủy.\n\n"
                + "Nếu bạn không thực hiện thao tác này, hãy liên hệ bộ phận hỗ trợ ngay.");
    }

    public void sendEmailChangeEmail(String toEmail,String token) {
        String url=UriComponentsBuilder.fromHttpUrl(publicBaseUrl)
                .pathSegment("api","v1","auth","verify-email-change").queryParam("token",token)
                .build().encode().toUriString();
        send(toEmail,"Xác minh email mới - Hệ thống Khách sạn",
                "Vui lòng xác minh email mới bằng liên kết sau. Email đăng nhập chỉ đổi sau khi xác minh thành công:\n\n"+url);
    }

    public void send(String toEmail, String subject, String text) {
        if (resendApiKey != null && !resendApiKey.isBlank()) {
            sendViaResend(toEmail, subject, text);
            return;
        }
        SimpleMailMessage email = new SimpleMailMessage();
        if (fromEmail != null && !fromEmail.isBlank()) {
            email.setFrom(fromEmail);
        }
        email.setTo(toEmail);
        email.setSubject(subject);
        email.setText(text);
        mailSender.send(email);
    }

    private void sendViaResend(String toEmail, String subject, String text) {
        if (fromEmail == null || fromEmail.isBlank()) {
            throw new MailSendException("HOTEL_MAIL_FROM is required for Resend delivery");
        }
        try {
            String body = json.writeValueAsString(Map.of(
                    "from", fromEmail, "to", List.of(toEmail), "subject", subject, "text", text));
            HttpRequest request = HttpRequest.newBuilder(URI.create(resendUrl))
                    .header("Authorization", "Bearer " + resendApiKey)
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(20))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new MailSendException("Resend rejected email with HTTP " + response.statusCode());
            }
        } catch (java.io.IOException e) {
            throw new MailSendException("Resend email delivery failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailSendException("Resend email delivery interrupted", e);
        }
    }
}
