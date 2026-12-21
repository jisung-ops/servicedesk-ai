package com.servicedesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.servicedesk.auth.MemberPrincipal;
import com.servicedesk.common.BusinessException;
import com.servicedesk.member.MemberRepository;
import com.servicedesk.ticket.TicketDtos.AddCommentRequest;
import com.servicedesk.ticket.TicketDtos.CreateTicketRequest;
import com.servicedesk.ticket.TicketDtos.TicketDetailResponse;
import com.servicedesk.ticket.TicketDtos.TicketSearchCondition;
import com.servicedesk.ticket.TicketService;
import com.servicedesk.ticket.TicketStatus;

/**
 * 실제 PostgreSQL(Testcontainers)과 시연용 데이터로 업무 흐름을 확인한다.
 * Docker가 없는 환경에서는 건너뛴다.
 * 자동 AI 분류는 끈다: 백그라운드 분류가 버전을 올리면 버전 확인 테스트가 그때그때 달라진다(분류는 ClassificationIntegrationTest).
 */
@SpringBootTest(properties = "servicedesk.ai.classification.auto=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class TicketFlowIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TicketService ticketService;

    @Autowired
    MemberRepository memberRepository;

    private MemberPrincipal principal(String email) {
        return MemberPrincipal.from(memberRepository.findByEmail(email).orElseThrow());
    }

    private TicketDetailResponse newTicket(MemberPrincipal customer, String title) {
        return ticketService.create(customer, new CreateTicketRequest(title, "통합 테스트 내용"));
    }

    @Test
    @DisplayName("로그인 → 세션으로 내 정보 조회 → 틀린 비밀번호는 401")
    void sessionLogin() throws Exception {
        var result = mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"customer@hanbit.demo\",\"password\":\"demo1234!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").value("한빛유통"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));

        mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"customer@hanbit.demo\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    @Test
    @DisplayName("고객사별 데이터 분리: 다른 회사 요청은 목록에 없고, 번호로 열어도 404")
    void tenantIsolation() {
        MemberPrincipal hanbit = principal("customer@hanbit.demo");
        MemberPrincipal daehan = principal("customer@daehan.demo");
        TicketDetailResponse hanbitTicket = newTicket(hanbit, "한빛 전용 요청");

        var daehanList = ticketService.search(daehan, new TicketSearchCondition(null, null, null, null, null),
                PageRequest.of(0, 100));
        assertThat(daehanList.getContent()).allMatch(t -> t.customerName().equals("대한물산"));

        Long otherId = hanbitTicket.summary().id();
        assertThatThrownBy(() -> ticketService.get(daehan, otherId))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("NOT_FOUND"));
        assertThatThrownBy(() -> ticketService.addComment(daehan, otherId, new AddCommentRequest("끼어들기", false, false)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("두 담당자가 동시에 '내가 맡기'를 누르면 한 명만 성공한다")
    void concurrentClaim() throws Exception {
        Long ticketId = newTicket(principal("customer@seojin.demo"), "동시 배정 테스트").summary().id();
        List<MemberPrincipal> agents = List.of(principal("agent1@servicedesk.demo"), principal("agent2@servicedesk.demo"));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(agents.size());
        List<Future<String>> results = new ArrayList<>();
        for (MemberPrincipal agent : agents) {
            Callable<String> task = () -> {
                start.await();
                try {
                    ticketService.claim(agent, ticketId);
                    return "OK";
                } catch (BusinessException e) {
                    return e.getCode();
                }
            };
            results.add(pool.submit(task));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> f : results) {
            outcomes.add(f.get());
        }
        pool.shutdown();

        assertThat(outcomes).containsExactlyInAnyOrder("OK", "ALREADY_ASSIGNED");
        TicketDetailResponse after = ticketService.get(agents.get(0), ticketId);
        assertThat(after.summary().status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(after.history()).filteredOn(h -> h.action().name().equals("ASSIGNED")).hasSize(1);
    }

    @Test
    @DisplayName("답변 후 고객 확인 → 고객이 추가 요청하면 다시 처리 중 → 확인하면 완료, 내부 메모는 고객에게 안 보임")
    void conversationFlow() {
        MemberPrincipal customer = principal("customer@hanbit.demo");
        MemberPrincipal agent = principal("agent1@servicedesk.demo");
        Long id = newTicket(customer, "대화 흐름 테스트").summary().id();

        ticketService.claim(agent, id);
        long v = ticketService.get(agent, id).version();
        ticketService.changeStatus(agent, id, TicketStatus.IN_PROGRESS, v);
        ticketService.addComment(agent, id, new AddCommentRequest("원인 파악 중 (내부)", true, false));
        TicketDetailResponse waiting = ticketService.addComment(agent, id,
                new AddCommentRequest("수정했습니다. 확인 부탁드립니다.", false, true));
        assertThat(waiting.summary().status()).isEqualTo(TicketStatus.WAITING_CUSTOMER);

        TicketDetailResponse customerView = ticketService.addComment(customer, id,
                new AddCommentRequest("한 군데가 아직 그대로예요.", false, false));
        assertThat(customerView.summary().status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(customerView.comments()).noneMatch(c -> c.internal());
        assertThat(customerView.history()).isNull();

        ticketService.addComment(agent, id, new AddCommentRequest("나머지도 고쳤습니다.", false, true));
        TicketDetailResponse done = ticketService.confirmResolved(customer, id);
        assertThat(done.summary().status()).isEqualTo(TicketStatus.RESOLVED);
        assertThat(done.resolvedAt()).isNotNull();
    }

    @Test
    @DisplayName("화면이 본 버전이 낡았으면 상태 변경을 거부한다(동시 수정 방지)")
    void staleVersionRejected() {
        MemberPrincipal agent = principal("agent1@servicedesk.demo");
        Long id = newTicket(principal("customer@hanbit.demo"), "버전 충돌 테스트").summary().id();
        ticketService.claim(agent, id);
        long current = ticketService.get(agent, id).version();
        ticketService.changeStatus(agent, id, TicketStatus.IN_PROGRESS, current);

        assertThatThrownBy(() -> ticketService.changeStatus(agent, id, TicketStatus.RESOLVED, current))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getCode()).isEqualTo("CONCURRENT_UPDATE"));
    }
}
