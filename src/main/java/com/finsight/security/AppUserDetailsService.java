package com.finsight.security;

import com.finsight.domain.AppUser;
import com.finsight.repository.UserRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Loads users from MongoDB for Spring Security form login. */
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public AppUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        AppUser u = userRepository.findByEmail(email.toLowerCase())
                .orElseThrow(() -> new UsernameNotFoundException("No user: " + email));
        return User.withUsername(u.getEmail())
                .password(u.getPasswordHash())
                .roles(u.getRole() == null ? "USER" : u.getRole().replace("ROLE_", ""))
                .build();
    }
}
