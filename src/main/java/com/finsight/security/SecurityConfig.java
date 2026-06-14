package com.finsight.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;

/**
 * Security: the app is mostly public so it still demos freely, but the premium
 * <b>Market Intelligence</b> (FII/DII smart-money signals) — the page {@code /market} and the
 * {@code /api/market} endpoint — requires login. Anonymous access to those is redirected to /login.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http,
                                           LoginSuccessHandler loginSuccessHandler,
                                           OAuthLoginSuccessHandler oauthSuccessHandler,
                                           LoginFailureHandler loginFailureHandler,
                                           @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId) throws Exception {
        http
                // CSRF off: the dashboard drives state-changing calls via fetch() and simple forms.
                // Fine for this local/demo app; enable with tokens for production.
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        // Premium, login-gated areas (page + its API).
                        .requestMatchers(
                                "/market", "/api/market",
                                "/picks", "/api/picks/**",
                                "/portfolio", "/api/portfolio/**").authenticated()
                        .anyRequest().permitAll())
                .formLogin(form -> form
                        .loginPage("/login")
                        .successHandler(loginSuccessHandler)   // return to the page they came from
                        .failureHandler(loginFailureHandler)   // unknown email -> signup; wrong password -> error
                        .permitAll())
                .logout(logout -> logout
                        .logoutSuccessUrl("/")
                        .permitAll());

        // Enable "Continue with Google" only when credentials are configured.
        if (StringUtils.hasText(googleClientId)) {
            http.oauth2Login(oauth -> oauth
                    .loginPage("/login")
                    .successHandler(oauthSuccessHandler));
        }
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
