package com.schemasentry.auth;

import com.schemasentry.auth.AuthDtos.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/auth/csrf")
    public Map<String, String> csrf(CsrfToken csrfToken) {
        return Map.of("token", csrfToken.getToken(), "headerName", csrfToken.getHeaderName());
    }

    @PostMapping("/auth/register")
    public ResponseEntity<UserProfileResponse> register(@Valid @RequestBody RegisterRequest req,
                                                        HttpServletResponse response) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(req, response));
    }

    @PostMapping("/auth/login")
    public UserProfileResponse login(@Valid @RequestBody LoginRequest req,
                                     HttpServletResponse response) {
        return authService.login(req, response);
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedUser user,
                                       HttpServletResponse response) {
        authService.logout(user, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/auth/me")
    public UserProfileResponse me(@AuthenticationPrincipal AuthenticatedUser user, CsrfToken csrfToken) {
        // Force eager CSRF cookie creation on session load
        csrfToken.getToken();
        return authService.getProfile(user.id());
    }

    @PostMapping("/organizations")
    public ResponseEntity<OrgMembershipDto> createOrg(@AuthenticationPrincipal AuthenticatedUser user,
                                                      @Valid @RequestBody CreateOrganizationRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.createOrganization(user, req));
    }

    @GetMapping("/organizations/{orgId}/members")
    public List<MemberDto> listMembers(@AuthenticationPrincipal AuthenticatedUser user,
                                       @PathVariable UUID orgId) {
        return authService.listMembers(user, orgId);
    }

    @PostMapping("/organizations/{orgId}/members")
    public ResponseEntity<MemberDto> addMember(@AuthenticationPrincipal AuthenticatedUser user,
                                               @PathVariable UUID orgId,
                                               @Valid @RequestBody AddMemberRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.addMember(user, orgId, req));
    }
}
