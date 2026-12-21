package com.servicedesk.ticket;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.servicedesk.member.Member;

public interface TicketRepository extends JpaRepository<Ticket, Long>, JpaSpecificationExecutor<Ticket> {

    /** 목록 조회: 고객사·담당자를 한 번에 가져와 N+1 조회를 막는다. */
    @Override
    @EntityGraph(attributePaths = {"customer", "assignee"})
    Page<Ticket> findAll(Specification<Ticket> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "requester", "assignee"})
    Optional<Ticket> findWithPeopleById(Long id);

    @Query(value = "select nextval('ticket_no_seq')", nativeQuery = true)
    long nextTicketSequence();

    /**
     * "내가 맡기": 아직 아무도 맡지 않은 요청만 조건부 UPDATE 한 번으로 가져간다.
     * 두 담당자가 동시에 눌러도 DB가 한 줄만 바꾸므로 한 명만 1을 받는다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Ticket t
               set t.assignee = :agent, t.status = com.servicedesk.ticket.TicketStatus.ASSIGNED,
                   t.updatedAt = :now, t.version = t.version + 1
             where t.id = :id and t.assignee is null and t.status = com.servicedesk.ticket.TicketStatus.RECEIVED
            """)
    int claimIfUnassigned(@Param("id") Long id, @Param("agent") Member agent, @Param("now") Instant now);
}
