package com.servicedesk.ticket;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.servicedesk.auth.MemberPrincipal;
import com.servicedesk.ticket.TicketDtos.AddCommentRequest;
import com.servicedesk.ticket.TicketDtos.AssignRequest;
import com.servicedesk.ticket.TicketDtos.ChangeStatusRequest;
import com.servicedesk.ticket.TicketDtos.CreateTicketRequest;
import com.servicedesk.ticket.TicketDtos.PageResponse;
import com.servicedesk.ticket.TicketDtos.TicketDetailResponse;
import com.servicedesk.ticket.TicketDtos.TicketSearchCondition;
import com.servicedesk.ticket.TicketDtos.TicketSummaryResponse;
import com.servicedesk.ticket.TicketDtos.UpdateClassificationRequest;
import com.servicedesk.ticket.ai.TicketClassificationService;

import jakarta.validation.Valid;

/**
 * 요청 API.
 * 수정 요청(PATCH)은 화면이 본 버전을 If-Match 헤더로 보내야 한다. 그사이 다른 담당자가 고쳤으면 409.
 */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketService ticketService;
    private final TicketClassificationService classificationService;

    public TicketController(TicketService ticketService, TicketClassificationService classificationService) {
        this.ticketService = ticketService;
        this.classificationService = classificationService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CUSTOMER')")
    public TicketDetailResponse create(@AuthenticationPrincipal MemberPrincipal principal,
            @Valid @RequestBody CreateTicketRequest request) {
        return ticketService.create(principal, request);
    }

    @GetMapping
    public PageResponse<TicketSummaryResponse> search(@AuthenticationPrincipal MemberPrincipal principal,
            TicketSearchCondition condition,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(ticketService.search(principal, condition, pageable));
    }

    @GetMapping("/{id}")
    public TicketDetailResponse get(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id) {
        return ticketService.get(principal, id);
    }

    @PostMapping("/{id}/comments")
    public TicketDetailResponse addComment(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id,
            @Valid @RequestBody AddCommentRequest request) {
        return ticketService.addComment(principal, id, request);
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasRole('CUSTOMER')")
    public TicketDetailResponse confirm(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id) {
        return ticketService.confirmResolved(principal, id);
    }

    @PostMapping("/{id}/claim")
    @PreAuthorize("hasAnyRole('AGENT', 'ADMIN')")
    public TicketDetailResponse claim(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id) {
        return ticketService.claim(principal, id);
    }

    @PatchMapping("/{id}/assignee")
    @PreAuthorize("hasRole('ADMIN')")
    public TicketDetailResponse assign(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id,
            @RequestHeader("If-Match") long version, @Valid @RequestBody AssignRequest request) {
        return ticketService.assign(principal, id, request.assigneeId(), version);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('AGENT', 'ADMIN')")
    public TicketDetailResponse changeStatus(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id,
            @RequestHeader("If-Match") long version, @Valid @RequestBody ChangeStatusRequest request) {
        return ticketService.changeStatus(principal, id, request.status(), version);
    }

    /** 분류 직접 수정(AI가 틀렸을 때). 이후 AI가 덮어쓰지 않는다. */
    @PatchMapping("/{id}/classification")
    @PreAuthorize("hasAnyRole('AGENT', 'ADMIN')")
    public TicketDetailResponse updateClassification(@AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long id, @RequestHeader("If-Match") long version,
            @Valid @RequestBody UpdateClassificationRequest request) {
        return ticketService.updateClassification(principal, id, request, version);
    }

    /**
     * AI로 다시 분류한다. 결과가 나올 때까지 기다렸다가 최신 상세를 돌려준다.
     * 분류에 실패해도 200이며, 응답의 classificationStatus가 FAILED로 온다.
     */
    @PostMapping("/{id}/classify")
    @PreAuthorize("hasAnyRole('AGENT', 'ADMIN')")
    public TicketDetailResponse reclassify(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable Long id) {
        classificationService.reclassify(id);
        return ticketService.get(principal, id);
    }
}
