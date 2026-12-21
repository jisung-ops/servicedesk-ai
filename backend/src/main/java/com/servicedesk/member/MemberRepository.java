package com.servicedesk.member;

import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {

    @EntityGraph(attributePaths = "customer")
    Optional<Member> findByEmail(String email);

    boolean existsByEmail(String email);
}
