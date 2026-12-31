package com.schemasentry.auth;

public enum OrgRole {
    OWNER(4),
    ADMIN(3),
    REVIEWER(2),
    DEVELOPER(1);

    private final int level;

    OrgRole(int level) {
        this.level = level;
    }

    public boolean atLeast(OrgRole required) {
        return this.level >= required.level;
    }
}
