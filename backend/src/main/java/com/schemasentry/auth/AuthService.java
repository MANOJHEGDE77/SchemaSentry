package com.schemasentry.auth;

import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.AuthDtos.*;
import com.schemasentry.common.ApiException;
import com.schemasentry.common.HashUtils;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final OrganizationMemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtCookieService jwtCookieService;
    private final AccessControlService accessControl;
    private final AuditService auditService;

    public AuthService(UserRepository userRepository,
                       OrganizationRepository organizationRepository,
                       OrganizationMemberRepository memberRepository,
                       PasswordEncoder passwordEncoder,
                       JwtCookieService jwtCookieService,
                       AccessControlService accessControl,
                       AuditService auditService) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtCookieService = jwtCookieService;
        this.accessControl = accessControl;
        this.auditService = auditService;
    }

    @Transactional
    public UserProfileResponse register(RegisterRequest req, HttpServletResponse response) {
        String email = req.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("EMAIL_EXISTS", "An account with this email already exists.");
        }

        Instant now = Instant.now();
        UserEntity user = new UserEntity(
                UUID.randomUUID(),
                email,
                passwordEncoder.encode(req.password()),
                req.fullName().trim(),
                now
        );
        userRepository.save(user);

        String orgName = (req.organizationName() != null && !req.organizationName().isBlank())
                ? req.organizationName().trim()
                : req.fullName().trim() + "'s Workspace";
        String slug = uniqueOrgSlug(orgName);

        OrganizationEntity org = new OrganizationEntity(UUID.randomUUID(), orgName, slug, now);
        organizationRepository.save(org);

        OrganizationMemberEntity member = new OrganizationMemberEntity(
                UUID.randomUUID(), org.getId(), user.getId(), OrgRole.OWNER, now
        );
        memberRepository.save(member);

        jwtCookieService.attachSessionCookie(response, jwtCookieService.createToken(user));
        AuthenticatedUser actor = new AuthenticatedUser(user.getId(), user.getEmail(), user.getFullName(), user.getTokenVersion());
        auditService.record(org.getId(), null, actor, OrgRole.OWNER.name(),
                "USER", user.getId(), "USER_REGISTERED", Map.of("organizationName", org.getName()));

        return buildProfile(user);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse login(LoginRequest req, HttpServletResponse response) {
        String email = req.email().trim().toLowerCase();
        UserEntity user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("Invalid email or password."));
        if (!user.isActive() || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("Invalid email or password.");
        }
        jwtCookieService.attachSessionCookie(response, jwtCookieService.createToken(user));
        return buildProfile(user);
    }

    @Transactional
    public void logout(AuthenticatedUser actor, HttpServletResponse response) {
        if (actor != null) {
            userRepository.findById(actor.id()).ifPresent(user -> {
                user.incrementTokenVersion();
                userRepository.save(user);
            });
        }
        jwtCookieService.clearSessionCookie(response);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(UUID userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("User not found."));
        return buildProfile(user);
    }

    @Transactional
    public OrgMembershipDto createOrganization(AuthenticatedUser actor, CreateOrganizationRequest req) {
        String name = req.name().trim();
        OrganizationEntity org = new OrganizationEntity(
                UUID.randomUUID(), name, uniqueOrgSlug(name), Instant.now()
        );
        organizationRepository.save(org);
        OrganizationMemberEntity member = new OrganizationMemberEntity(
                UUID.randomUUID(), org.getId(), actor.id(), OrgRole.OWNER, Instant.now()
        );
        memberRepository.save(member);
        auditService.record(org.getId(), null, actor, OrgRole.OWNER.name(),
                "ORGANIZATION", org.getId(), "ORGANIZATION_CREATED", Map.of("name", name));
        return new OrgMembershipDto(org.getId(), org.getName(), org.getSlug(), OrgRole.OWNER);
    }

    @Transactional(readOnly = true)
    public List<MemberDto> listMembers(AuthenticatedUser actor, UUID organizationId) {
        accessControl.requireOrgRole(actor.id(), organizationId, OrgRole.DEVELOPER);
        return memberRepository.findByOrganizationId(organizationId).stream()
                .map(m -> {
                    UserEntity u = userRepository.findById(m.getUserId()).orElse(null);
                    if (u == null) return null;
                    return new MemberDto(m.getId(), u.getId(), u.getEmail(), u.getFullName(), m.getRole(), m.getCreatedAt());
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Transactional
    public MemberDto addMember(AuthenticatedUser actor, UUID organizationId, AddMemberRequest req) {
        OrganizationMemberEntity caller = accessControl.requireOrgRole(actor.id(), organizationId, OrgRole.ADMIN);
        OrgRole targetRole = req.role() == null ? OrgRole.DEVELOPER : req.role();
        if (targetRole == OrgRole.OWNER && caller.getRole() != OrgRole.OWNER) {
            throw ApiException.forbidden("Only an organization owner can assign OWNER role.");
        }
        UserEntity user = userRepository.findByEmailIgnoreCase(req.email().trim())
                .orElseThrow(() -> ApiException.notFound("No registered user found with that email."));
        OrganizationMemberEntity member = memberRepository
                .findByOrganizationIdAndUserId(organizationId, user.getId())
                .orElse(null);
        if (member != null) {
            if (member.getRole() == OrgRole.OWNER && caller.getRole() != OrgRole.OWNER) {
                throw ApiException.forbidden("Cannot modify an organization owner's role.");
            }
            member.setRole(targetRole);
            memberRepository.save(member);
        } else {
            member = new OrganizationMemberEntity(
                    UUID.randomUUID(), organizationId, user.getId(), targetRole, Instant.now()
            );
            memberRepository.save(member);
        }
        auditService.record(organizationId, null, actor, caller.getRole().name(),
                "ORGANIZATION_MEMBER", member.getId(), "MEMBER_UPSERTED",
                Map.of("memberEmail", user.getEmail(), "role", targetRole.name()));
        return new MemberDto(member.getId(), user.getId(), user.getEmail(), user.getFullName(), member.getRole(), member.getCreatedAt());
    }

    private UserProfileResponse buildProfile(UserEntity user) {
        List<OrgMembershipDto> orgs = memberRepository.findByUserId(user.getId()).stream()
                .map(m -> {
                    OrganizationEntity org = organizationRepository.findById(m.getOrganizationId()).orElse(null);
                    if (org == null) return null;
                    return new OrgMembershipDto(org.getId(), org.getName(), org.getSlug(), m.getRole());
                })
                .filter(java.util.Objects::nonNull)
                .toList();
        return new UserProfileResponse(user.getId(), user.getEmail(), user.getFullName(), orgs, user.getCreatedAt());
    }

    private String uniqueOrgSlug(String name) {
        String base = HashUtils.slugify(name);
        String candidate = base;
        int attempt = 1;
        while (organizationRepository.existsBySlug(candidate)) {
            candidate = base + "-" + attempt++;
        }
        return candidate;
    }
}
