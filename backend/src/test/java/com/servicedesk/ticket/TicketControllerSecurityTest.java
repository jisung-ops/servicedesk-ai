package com.servicedesk.ticket;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.servicedesk.auth.MemberDetailsService;
import com.servicedesk.auth.MemberPrincipal;
import com.servicedesk.auth.SecurityConfig;
import com.servicedesk.member.MemberRole;
import com.servicedesk.ticket.ai.TicketClassificationService;

/** 컨트롤러 앞단의 보안 규칙: 로그인, 역할, CSRF, 입력 검사. 서비스는 가짜(mock)로 바꾼다. */
@WebMvcTest(TicketController.class)
@Import(SecurityConfig.class)
class TicketControllerSecurityTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    TicketService ticketService;

    @MockitoBean
    MemberDetailsService memberDetailsService;

    @MockitoBean
    TicketClassificationService classificationService;

    private static final MemberPrincipal CUSTOMER = new MemberPrincipal(1L, "c@hanbit.demo", "이서연",
            MemberRole.CUSTOMER, 10L, "한빛유통", null);
    private static final MemberPrincipal AGENT = new MemberPrincipal(2L, "a@demo", "박지훈", MemberRole.AGENT, null,
            null, null);

    private static final String VALID_BODY = """
            {"title":"결제 오류","content":"결제 후 상태가 바뀌지 않습니다."}
            """;

    @Test
    @DisplayName("댓글은 내용만 보내도 된다: 생략한 플래그는 false")
    void commentFlagsDefaultToFalse() throws Exception {
        mvc.perform(post("/api/tickets/1/comments").with(user(CUSTOMER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"확인했습니다.\"}"))
                .andExpect(status().isOk());
        verify(ticketService).addComment(eq(CUSTOMER), eq(1L),
                eq(new TicketDtos.AddCommentRequest("확인했습니다.", false, false)));
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void anonymousGets401() throws Exception {
        mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("CSRF 토큰 없는 등록 요청은 403")
    void postWithoutCsrfIsForbidden() throws Exception {
        mvc.perform(post("/api/tickets").with(user(CUSTOMER))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("고객사 직원은 요청을 등록할 수 있다")
    void customerCanCreate() throws Exception {
        mvc.perform(post("/api/tickets").with(user(CUSTOMER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated());
        verify(ticketService).create(eq(CUSTOMER), any());
    }

    @Test
    @DisplayName("담당자는 요청을 등록할 수 없다(403)")
    void agentCannotCreate() throws Exception {
        mvc.perform(post("/api/tickets").with(user(AGENT)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("고객사 직원은 '내가 맡기'·상태 변경을 할 수 없다(403)")
    void customerCannotUseAgentActions() throws Exception {
        mvc.perform(post("/api/tickets/5/claim").with(user(CUSTOMER)).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/tickets/5/status").with(user(CUSTOMER)).with(csrf()).header("If-Match", "0")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("담당자 배정은 관리자만 가능(담당자는 403)")
    void onlyAdminAssigns() throws Exception {
        mvc.perform(patch("/api/tickets/5/assignee").with(user(AGENT)).with(csrf()).header("If-Match", "0")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"assigneeId\":3}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("빈 제목·너무 긴 제목은 400과 항목별 메시지")
    void validationErrors() throws Exception {
        String longTitle = "가".repeat(201);
        mvc.perform(post("/api/tickets").with(user(CUSTOMER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + longTitle + "\",\"content\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.fields.title").exists())
                .andExpect(jsonPath("$.fields.content").exists());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("상태 변경은 If-Match(버전) 헤더가 있어야 한다")
    void statusChangeRequiresVersion() throws Exception {
        mvc.perform(patch("/api/tickets/5/status").with(user(AGENT)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        mvc.perform(patch("/api/tickets/5/status").with(user(AGENT)).with(csrf()).header("If-Match", "3")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());
        verify(ticketService).changeStatus(eq(AGENT), eq(5L), eq(TicketStatus.IN_PROGRESS), anyLong());
    }

    @Test
    @DisplayName("없는 상태 값, 숫자가 아닌 버전, 깨진 JSON은 500이 아니라 400")
    void malformedRequestsAre400() throws Exception {
        mvc.perform(patch("/api/tickets/5/status").with(user(AGENT)).with(csrf()).header("If-Match", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DELETED\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/tickets/5/status").with(user(AGENT)).with(csrf()).header("If-Match", "abc")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/tickets").with(user(CUSTOMER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/tickets/abc").with(user(CUSTOMER)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("고객사 직원은 분류를 고치거나 AI 재분류를 요청할 수 없다(403)")
    void customerCannotTouchClassification() throws Exception {
        mvc.perform(patch("/api/tickets/5/classification").with(user(CUSTOMER)).with(csrf()).header("If-Match", "0")
                        .contentType(MediaType.APPLICATION_JSON).content(CLASSIFICATION_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/tickets/5/classify").with(user(CUSTOMER)).with(csrf()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ticketService, classificationService);
    }

    @Test
    @DisplayName("분류 직접 수정: 네 항목 모두 필요하고, 정해진 값만 받는다")
    void classificationValidation() throws Exception {
        mvc.perform(patch("/api/tickets/5/classification").with(user(AGENT)).with(csrf()).header("If-Match", "2")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"BUG\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.module").exists())
                .andExpect(jsonPath("$.fields.priority").exists());
        mvc.perform(patch("/api/tickets/5/classification").with(user(AGENT)).with(csrf()).header("If-Match", "2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CLASSIFICATION_BODY.replace("ACCOUNT", "PAYROLL")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(ticketService);

        mvc.perform(patch("/api/tickets/5/classification").with(user(AGENT)).with(csrf()).header("If-Match", "2")
                        .contentType(MediaType.APPLICATION_JSON).content(CLASSIFICATION_BODY))
                .andExpect(status().isOk());
        verify(ticketService).updateClassification(eq(AGENT), eq(5L), eq(new TicketDtos.UpdateClassificationRequest(
                TicketType.QUESTION, TicketModule.ACCOUNT, Sentiment.NEUTRAL, TicketPriority.LOW)), eq(2L));
    }

    @Test
    @DisplayName("담당자의 AI 재분류 요청은 분류 후 최신 상세를 돌려준다")
    void agentCanReclassify() throws Exception {
        mvc.perform(post("/api/tickets/5/classify").with(user(AGENT)).with(csrf()))
                .andExpect(status().isOk());
        verify(classificationService).reclassify(5L);
        verify(ticketService).get(AGENT, 5L);
    }

    private static final String CLASSIFICATION_BODY = """
            {"type":"QUESTION","module":"ACCOUNT","sentiment":"NEUTRAL","priority":"LOW"}
            """;
}
