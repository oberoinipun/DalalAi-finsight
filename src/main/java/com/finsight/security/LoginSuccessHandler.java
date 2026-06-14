package com.finsight.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * After login, return the user to where they came from:
 * <ol>
 *   <li>the protected URL they were blocked from (Spring's saved request), else</li>
 *   <li>the page they opened the login from (PRIOR_URL captured on GET /login), else</li>
 *   <li>the dashboard ("/").</li>
 * </ol>
 */
@Component
@Primary
public class LoginSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    public static final String PRIOR_URL = "PRIOR_URL";

    public LoginSuccessHandler() {
        setDefaultTargetUrl("/");
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        SavedRequest saved = new HttpSessionRequestCache().getRequest(request, response);
        HttpSession session = request.getSession(false);
        if (saved == null && session != null) {
            Object prior = session.getAttribute(PRIOR_URL);
            if (prior instanceof String p && !p.isBlank()) {
                session.removeAttribute(PRIOR_URL);
                getRedirectStrategy().sendRedirect(request, response, p);
                return;
            }
        }
        super.onAuthenticationSuccess(request, response, authentication);
    }
}
