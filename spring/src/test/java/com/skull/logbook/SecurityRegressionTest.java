package com.skull.logbook;

import com.skull.logbook.constant.Role;
import com.skull.logbook.controller.AuthController;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.UserRepository;
import com.skull.logbook.security.PrincipalDetails;
import com.skull.logbook.service.MailService;
import com.skull.logbook.service.SftpService;
import com.skull.logbook.service.UserService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 이미 고친 보안 문제가 다시 생기지 않는지 확인 */
class SecurityRegressionTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void userCannotPromoteSelfToAdmin() {
        UserRepository userRepository = mock(UserRepository.class);
        UserService userService = new UserService(userRepository, null, null, null, null, null, null, null);
        ReflectionTestUtils.setField(userService, "roleToggleAllowedUserIds", "1");
        PrincipalDetails principal = new PrincipalDetails(User.builder().id(7L).loginId("user").role(Role.USER).build());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        assertThatThrownBy(() -> userService.updateMyRole(Role.ADMIN)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(userRepository);
    }

    @Test
    void sftpRejectsPathTraversal() {
        SftpService sftpService = new SftpService();
        MockMultipartFile image = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1});
        MockMultipartFile script = new MockMultipartFile("file", "a.jsp", "image/png", new byte[]{1});

        assertThatThrownBy(() -> sftpService.uploadFile(image, "blogItems", 7L, "temp", "..")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sftpService.uploadFile(script, "blogItems", 7L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sftpService.downloadFileWithPath("..", 7L, "a.png")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sftpService.downloadFileWithPath("profile", 7L, "../8/a.png")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emailCodeIsDiscardedAfterRepeatedMisses() {
        MailService mailService = mailService();
        String code = mailService.sendAuthMail("a@example.com");
        for (int i = 0; i < 5; i++) {
            assertThat(mailService.verifyEmailCode("a@example.com", "wrong")).isNull();
        }

        assertThat(mailService.verifyEmailCode("a@example.com", code)).isNull();
    }

    @Test
    void emailVerificationTokenWorksOnce() {
        MailService mailService = mailService();
        String token = mailService.verifyEmailCode("a@example.com", mailService.sendAuthMail("a@example.com"));

        assertThat(mailService.verifyToken("made-up")).isNull();
        assertThat(mailService.verifyToken(token)).isEqualTo("a@example.com");
        assertThat(mailService.verifyToken(token)).isNull();
    }

    @Test
    void changePasswordRequiresLogin() {
        UserService userService = mock(UserService.class);
        AuthController controller = new AuthController(userService, null, null, null, null, null);

        var response = controller.changePassword(Map.of("userId", "1", "oldPassword", "a", "newPassword", "b"), null);

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        verifyNoInteractions(userService);
    }

    private static MailService mailService() {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(call -> new MimeMessage((Session) null));
        MailService mailService = new MailService(sender);
        ReflectionTestUtils.setField(mailService, "senderEmail", "logbook@example.com");
        return mailService;
    }
}
