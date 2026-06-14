package com.finsight.web;

import com.finsight.domain.AppUser;
import com.finsight.repository.UserRepository;
import com.finsight.security.LoginSuccessHandler;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.net.URI;
import java.time.Instant;

/** Login + signup pages (Spring Security handles the actual POST /login authentication). */
@Controller
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean googleEnabled;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder,
                          @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.googleEnabled = StringUtils.hasText(googleClientId);
    }

    @GetMapping("/login")
    public String login(Model model, HttpServletRequest request) {
        model.addAttribute("googleEnabled", googleEnabled);
        // Remember the page the user came from, so we can return them there after login.
        String prior = priorPath(request.getHeader("Referer"));
        if (prior != null) {
            request.getSession().setAttribute(LoginSuccessHandler.PRIOR_URL, prior);
        }
        return "login";
    }

    /** Extract a safe same-origin relative path from a Referer (ignore login/signup themselves). */
    private String priorPath(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            String path = URI.create(referer).getPath();
            if (path == null || path.isBlank() || path.startsWith("/login") || path.startsWith("/signup")) {
                return null;
            }
            return path;
        } catch (Exception e) {
            return null;
        }
    }

    @GetMapping("/signup")
    public String signup(Model model) {
        model.addAttribute("googleEnabled", googleEnabled);
        return "signup";
    }

    @PostMapping("/signup")
    public String register(@RequestParam String email,
                           @RequestParam String password,
                           @RequestParam(required = false) String displayName) {
        String normalized = email == null ? "" : email.trim().toLowerCase();
        if (normalized.isBlank() || password == null || password.length() < 6) {
            return "redirect:/signup?error=invalid";
        }
        if (userRepository.existsByEmail(normalized)) {
            return "redirect:/signup?error=exists";
        }
        userRepository.save(AppUser.builder()
                .email(normalized)
                .passwordHash(passwordEncoder.encode(password))
                .displayName(displayName == null || displayName.isBlank() ? normalized.split("@")[0] : displayName.trim())
                .role("ROLE_USER")
                .createdAt(Instant.now())
                .build());
        return "redirect:/login?registered";
    }
}
