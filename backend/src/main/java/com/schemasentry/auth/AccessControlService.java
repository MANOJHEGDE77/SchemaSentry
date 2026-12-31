package com.schemasentry.auth;

import com.schemasentry.common.ApiException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AccessControlService {

    private final OrganizationMemberRepository memberRepository;

    public AccessControlService(OrganizationMemberRepository memberRepository) {
        this.memberRepository = memberRepository;
    }

    public OrganizationMemberEntity requireOrgRole(UUID userId, UUID organizationId, OrgRole minRole) {
        OrganizationMemberEntity member = memberRepository
                .findByOrganizationIdAndUserId(organizationId, userId)
                .orElseThrow(() -> ApiException.forbidden("You are not a member of this organization."));
        if (!member.getRole().atLeast(minRole)) {
            throw ApiException.forbidden("Requires role " + minRole.name() + " or higher.");
        }
        return member;
    }

    public boolean hasOrgRole(UUID userId, UUID organizationId, OrgRole minRole) {
        return memberRepository.findByOrganizationIdAndUserId(organizationId, userId)
                .map(m -> m.getRole().atLeast(minRole))
                .orElse(false);
    }
}
