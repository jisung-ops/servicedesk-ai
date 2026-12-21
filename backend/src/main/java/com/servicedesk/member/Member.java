package com.servicedesk.member;

import java.time.Instant;

import com.servicedesk.customer.Customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

@Entity
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 200)
    private String email;

    @Column(nullable = false, length = 200)
    private String passwordHash;

    @Column(nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberRole role;

    /** 고객사 직원만 값이 있다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @Column(nullable = false)
    private Instant createdAt;

    protected Member() {
    }

    private Member(String email, String passwordHash, String name, MemberRole role, Customer customer, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.name = name;
        this.role = role;
        this.customer = customer;
        this.createdAt = createdAt;
    }

    public static Member customerUser(String email, String passwordHash, String name, Customer customer, Instant now) {
        if (customer == null) {
            throw new IllegalArgumentException("고객사 직원은 고객사가 있어야 합니다.");
        }
        return new Member(email, passwordHash, name, MemberRole.CUSTOMER, customer, now);
    }

    public static Member staff(String email, String passwordHash, String name, MemberRole role, Instant now) {
        if (!role.isStaff()) {
            throw new IllegalArgumentException("담당자·관리자 역할만 만들 수 있습니다.");
        }
        return new Member(email, passwordHash, name, role, null, now);
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getName() {
        return name;
    }

    public MemberRole getRole() {
        return role;
    }

    public Customer getCustomer() {
        return customer;
    }

    public boolean isStaff() {
        return role.isStaff();
    }
}
