package com.finsight.security;

import com.finsight.domain.AppUser;
import com.finsight.repository.UserRepository;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;

/**
 * On successful Google login, provisions an {@link AppUser} (if new) from the Google profile, then
 * returns the user to where they came from (same logic as form login — saved request / PRIOR_URL / "/").
 */
@Component
public class OAuthLoginSuccessHandler extends LoginSuccessHandler {

    private final UserRepository userRepository;

    public OAuthLoginSuccessHandler(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        if (authentication.getPrincipal() instanceof OAuth2User user) {
            String email = (String) user.getAttribute("email");
            if (email != null && !userRepository.existsByEmail(email.toLowerCase())) {
                String name = (String) user.getAttribute("name");
                userRepository.save(AppUser.builder()
                        .email(email.toLowerCase())
                        .passwordHash("{oauth-google}")   // no password login for Google users
                        .displayName(name != null ? name : email.split("@")[0])
                        .role("ROLE_USER")
                        .createdAt(Instant.now())
                        .build());
            }
        }
        super.onAuthenticationSuccess(request, response, authentication);
    }
}
