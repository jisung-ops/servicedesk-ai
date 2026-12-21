package com.servicedesk.auth;

import java.io.Serial;
import java.util.Collection;
import java.util.List;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import com.servicedesk.member.Member;
import com.servicedesk.member.MemberRole;

/**
 * 로그인한 사용자. 세션에 저장되므로 엔티티가 아닌 값만 담는다.
 * customerId는 고객사 직원만 있고, 데이터 분리 검사에 쓴다.
 */
public final class MemberPrincipal implements UserDetails, CredentialsContainer {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Long id;
    private final String email;
    private final String name;
    private final MemberRole role;
    private final Long customerId;
    private final String customerName;
    private transient String passwordHash;

    public MemberPrincipal(Long id, String email, String name, MemberRole role, Long customerId, String customerName,
            String passwordHash) {
        this.id = id;
        this.email = email;
        this.name = name;
        this.role = role;
        this.customerId = customerId;
        this.customerName = customerName;
        this.passwordHash = passwordHash;
    }

    public static MemberPrincipal from(Member member) {
        var customer = member.getCustomer();
        return new MemberPrincipal(member.getId(), member.getEmail(), member.getName(), member.getRole(),
                customer == null ? null : customer.getId(), customer == null ? null : customer.getName(),
                member.getPasswordHash());
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    public MemberRole role() {
        return role;
    }

    public Long customerId() {
        return customerId;
    }

    public String customerName() {
        return customerName;
    }

    public boolean isStaff() {
        return role.isStaff();
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public void eraseCredentials() {
        this.passwordHash = null;
    }
}
