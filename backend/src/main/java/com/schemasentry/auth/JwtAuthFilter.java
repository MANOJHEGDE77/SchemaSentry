package com.schemasentry.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtCookieService jwtCookieService;
    private final UserRepository userRepository;

    public JwtAuthFilter(JwtCookieService jwtCookieService, UserRepository userRepository) {
        this.jwtCookieService = jwtCookieService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Optional<String> rawToken = jwtCookieService.extractCookie(request);
        if (rawToken.isPresent() && SecurityContextHolder.getContext().getAuthentication() == null) {
            jwtCookieService.parseAndVerify(rawToken.get()).ifPresent(claims -> {
                userRepository.findById(claims.userId()).ifPresent(user -> {
                    if (user.isActive() && user.getTokenVersion() == claims.tokenVersion()) {
                        AuthenticatedUser principal = new AuthenticatedUser(
                                user.getId(), user.getEmail(), user.getFullName(), user.getTokenVersion()
                        );
                        var auth = new UsernamePasswordAuthenticationToken(
                                principal,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_USER"))
                        );
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    }
                });
            });
        }
        filterChain.doFilter(request, response);
    }
}
