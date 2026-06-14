package com.finsight.security;

import com.finsight.repository.UserRepository;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * On failed login: if no account exists for the submitted email, send the user to sign-up
 * (with the email prefilled); otherwise it was a wrong password — back to login with an error.
 */
@Component
public class LoginFailureHandler implements AuthenticationFailureHandler {

    private final UserRepository userRepository;

    public LoginFailureHandler(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        String email = request.getParameter("username");
        String normalized = email == null ? "" : email.trim().toLowerCase();
        if (!normalized.isBlank() && !userRepository.existsByEmail(normalized)) {
            response.sendRedirect("/signup?new&email=" + URLEncoder.encode(email.trim(), StandardCharsets.UTF_8));
        } else {
            response.sendRedirect("/login?error");
        }
    }
}
