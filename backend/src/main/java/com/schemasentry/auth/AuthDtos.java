package com.schemasentry.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotBlank @Size(min = 2, max = 160) String fullName,
            @Size(max = 160) String organizationName
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record OrgMembershipDto(
            UUID organizationId,
            String organizationName,
            String organizationSlug,
            OrgRole role
    ) {}

    public record UserProfileResponse(
            UUID id,
            String email,
            String fullName,
            List<OrgMembershipDto> organizations,
            Instant createdAt
    ) {}

    public record MemberDto(
            UUID id,
            UUID userId,
            String email,
            String fullName,
            OrgRole role,
            Instant createdAt
    ) {}

    public record AddMemberRequest(
            @NotBlank @Email String email,
            OrgRole role
    ) {}

    public record CreateOrganizationRequest(
            @NotBlank @Size(min = 2, max = 160) String name
    ) {}
}
