package com.daesung.sales.sendreservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.sendreservation.entity.SendReservationStatus;
import com.daesung.sales.sendreservation.repository.SendReservationRepository;
import com.daesung.sales.sendreservation.repository.SendReservationTargetRepository;
import com.daesung.sales.sendreservation.service.SendReservationStep;
import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 예약발송 — 받아 적는 규칙과 <b>두 번 보내지 않는 자물쇠</b>.
 *
 * <p>‼️가장 중요한 것은 {@code 두_서버가_동시에_집어도_하나만_가져간다} 다.
 * 서버가 둘(운영·시험)이고 같은 배포가 올라가므로, 자물쇠가 없으면 <b>같은 예약이 두 번 나간다.</b>
 * 메일·문자는 되돌릴 수 없다 — 나간 뒤에 아는 종류의 사고다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("예약발송 — 등록 규칙 · 수정/취소 · 두 번 발송 방지")
class SendReservationIntegrationTest extends IntegrationTestSupport {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    @Autowired
    private SendReservationRepository repository;

    @Autowired
    private SendReservationTargetRepository targetRepository;

    @Autowired
    private SendReservationStep step;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager txManager;

    /** 엔티티를 직접 고치는 준비 작업은 트랜잭션 안에서 해야 한다. */
    private void txRun(Runnable work) {
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> work.run());
    }

    /**
     * ‼️{@code claim} 은 UPDATE 라 <b>트랜잭션 안에서만</b> 돈다.
     * 테스트에서 그냥 부르면 "No EntityManager with actual transaction" 으로 깨진다
     * (같은 클래스 안의 {@code @Transactional} 은 프록시를 안 거쳐 적용되지 않는다 — 템플릿으로 직접 연다).
     */
    private int claim(long id, String host) {
        return new org.springframework.transaction.support.TransactionTemplate(txManager)
                .execute(status -> repository.claim(id, host, LocalDateTime.now()));
    }

    private static String later() {
        return LocalDateTime.now().plusDays(1).format(TS);
    }

    private Map<String, Object> mail(String when, List<Map<String, String>> targets) {
        Map<String, Object> m = new HashMap<>();
        m.put("channel", "EMAIL");
        m.put("title", "예약 시험");
        m.put("body", "본문입니다");
        m.put("sender", "noreply@daesung.co.kr");
        m.put("senderName", "대성");
        m.put("scheduledAt", when);
        m.put("targets", targets);
        return m;
    }

    /** 파일 한 개를 multipart 로 올린다. */
    private JsonNode upload(String path, String filename, byte[] content) {
        org.springframework.util.MultiValueMap<String, Object> form =
                new org.springframework.util.LinkedMultiValueMap<>();
        form.add("file", new org.springframework.core.io.ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        org.springframework.http.HttpHeaders h = new org.springframework.http.HttpHeaders();
        h.setContentType(org.springframework.http.MediaType.MULTIPART_FORM_DATA);
        h.setBearerAuth(token());
        try {
            return om.readTree(rest.postForEntity("/api/v1" + path,
                    new org.springframework.http.HttpEntity<>(form, h), String.class).getBody());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> to(String recipient, String name) {
        Map<String, String> t = new HashMap<>();
        t.put("recipient", recipient);
        t.put("displayName", name);
        return t;
    }

    @Test
    @DisplayName("★등록하면 대기 상태로 들어가고, 수신처가 그대로 달린다")
    void 등록() {
        token();
        JsonNode res = post("/send-reservations",
                mail(later(), List.of(to("a@x.co.kr", "가"), to("b@x.co.kr", "나"))));

        assertThat(res.path("success").asBoolean()).as("%s", res).isTrue();
        JsonNode d = res.path("data");
        assertThat(d.path("statusName").asText()).isEqualTo("대기");
        assertThat(d.path("totalCount").asInt()).isEqualTo(2);
        assertThat(d.path("createdBy").asText())
                .as("‼️누가 걸었는지는 **서버가 검증한 신원**이어야 한다").isNotBlank();
    }

    @Test
    @DisplayName("‼️지난 시각은 거부 — 넣는 순간 바로 나가 「예약」이 아니게 된다")
    void 지난_시각_거부() {
        token();
        String past = LocalDateTime.now().minusMinutes(1).format(TS);
        JsonNode res = post("/send-reservations", mail(past, List.of(to("a@x.co.kr", "가"))));

        assertThat(res.path("success").asBoolean()).isFalse();
        assertThat(res.path("error").path("message").asText()).contains("지났");
    }

    @Test
    @DisplayName("‼️문자 1000자 초과는 **등록할 때** 막는다 — 보낼 때 알면 늦다")
    void 문자_길이_초과() {
        token();
        Map<String, Object> m = new HashMap<>();
        m.put("channel", "SMS");
        m.put("body", "가".repeat(1001));
        m.put("sender", "02-880-2301");
        m.put("scheduledAt", later());
        m.put("targets", List.of(to("010-1234-5678", "가")));

        JsonNode res = post("/send-reservations", m);
        assertThat(res.path("success").asBoolean()).isFalse();
        assertThat(res.path("error").path("message").asText()).contains("1000자");
    }

    @Test
    @DisplayName("★형식이 아니거나 겹치는 수신처는 **버리지 않고 「건너뜀」으로 남긴다**")
    void 형식오류와_중복은_남긴다() {
        token();
        JsonNode res = post("/send-reservations", mail(later(), List.of(
                to("ok@x.co.kr", "정상"),
                to("ok@x.co.kr", "중복"),
                to("골뱅이없음", "형식오류"))));

        assertThat(res.path("success").asBoolean()).as("%s", res).isTrue();
        JsonNode targets = res.path("data").path("targets");
        assertThat(targets).hasSize(3);

        Map<String, String> byName = new HashMap<>();
        targets.forEach(t -> byName.put(t.path("displayName").asText(), t.path("statusName").asText()));

        assertThat(byName.get("정상")).isEqualTo("대기");
        assertThat(byName.get("중복")).as("‼️조용히 사라지면 담당자는 보낸 줄 안다").isEqualTo("건너뜀");
        assertThat(byName.get("형식오류")).isEqualTo("건너뜀");
    }

    @Test
    @DisplayName("★수정은 대기 중일 때만 — 발송 수단은 못 바꾼다")
    void 수정() {
        token();
        long id = post("/send-reservations", mail(later(), List.of(to("a@x.co.kr", "가"))))
                .path("data").path("id").asLong();

        Map<String, Object> edit = mail(later(), List.of(to("c@x.co.kr", "다"), to("d@x.co.kr", "라")));
        edit.put("title", "고친 제목");
        JsonNode res = put("/send-reservations/" + id, edit);

        assertThat(res.path("success").asBoolean()).as("%s", res).isTrue();
        assertThat(res.path("data").path("title").asText()).isEqualTo("고친 제목");
        assertThat(res.path("data").path("totalCount").asInt())
                .as("수신처를 통째로 갈아 끼운다").isEqualTo(2);

        Map<String, Object> toSms = mail(later(), List.of(to("a@x.co.kr", "가")));
        toSms.put("channel", "SMS");
        assertThat(put("/send-reservations/" + id, toSms).path("error").path("message").asText())
                .as("‼️길이 제한·첨부 규칙이 달라 조용히 바꾸면 내용이 잘린다")
                .contains("발송 수단은 바꿀 수 없");
    }

    @Test
    @DisplayName("★취소는 줄을 지우지 않고 **취소 상태로 남긴다** — 누가 언제 거뒀는지가 남아야 한다")
    void 취소() {
        token();
        long id = post("/send-reservations", mail(later(), List.of(to("a@x.co.kr", "가"))))
                .path("data").path("id").asLong();

        JsonNode res = del("/send-reservations/" + id);
        assertThat(res.path("success").asBoolean()).as("%s", res).isTrue();
        assertThat(res.path("data").path("statusName").asText()).isEqualTo("취소");
        assertThat(res.path("data").path("canceledBy").asText()).isNotBlank();

        assertThat(get("/send-reservations/" + id).path("data").path("statusName").asText())
                .as("지워지지 않고 조회된다").isEqualTo("취소");

        assertThat(del("/send-reservations/" + id).path("error").path("message").asText())
                .as("이미 거둔 것을 또 거두지 않는다").contains("취소할 수 없");
    }

    @Test
    @DisplayName("★첨부는 **DB 에 담는다** — 도커라 서버 폴더에 두면 재배포 때 사라진다")
    void 첨부_올리기() {
        token();
        long id = post("/send-reservations", mail(later(), List.of(to("a@x.co.kr", "가"))))
                .path("data").path("id").asLong();

        JsonNode res = upload("/send-reservations/" + id + "/files", "안내문.pdf", "내용".getBytes());
        assertThat(res.path("success").asBoolean()).as("%s", res).isTrue();
        assertThat(res.path("data").path("fileCount").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("‼️문자는 이미지 **1개**만 — 두 개째를 조용히 버리면 담당자는 둘 다 간 줄 안다")
    void 문자_첨부는_하나만() {
        token();
        Map<String, Object> m = new HashMap<>();
        m.put("channel", "SMS");
        m.put("body", "문자 본문");
        m.put("sender", "02-880-2301");
        m.put("scheduledAt", later());
        m.put("targets", List.of(to("010-1234-5678", "가")));
        long id = post("/send-reservations", m).path("data").path("id").asLong();

        assertThat(upload("/send-reservations/" + id + "/files", "a.jpg", "1".getBytes())
                .path("success").asBoolean()).isTrue();

        JsonNode second = upload("/send-reservations/" + id + "/files", "b.jpg", "2".getBytes());
        assertThat(second.path("success").asBoolean()).isFalse();
        assertThat(second.path("error").path("message").asText()).contains("이미지 1개");
    }

    @Test
    @DisplayName("★★두 서버가 동시에 집어도 **하나만** 가져간다 — 없으면 같은 메일이 두 번 나간다")
    void 두_서버가_동시에_집어도_하나만_가져간다() throws Exception {
        token();
        long id = post("/send-reservations", mail(later(), List.of(to("a@x.co.kr", "가"))))
                .path("data").path("id").asLong();

        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        List<Callable<Integer>> jobs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String host = "server-" + i;
            jobs.add(() -> claim(id, host));
        }
        int won = 0;
        try {
            for (Future<Integer> f : pool.invokeAll(jobs)) {
                won += f.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(won)
                .as("‼️2 이상이면 같은 예약이 그만큼 더 나간다. 메일·문자는 되돌릴 수 없다")
                .isEqualTo(1);
        assertThat(repository.findById(id).orElseThrow().getStatus())
                .isEqualTo(SendReservationStatus.SENDING);
    }

    @Test
    @DisplayName("★바로 보내기 — 시각을 비우면 지금 보낸다")
    void 바로보내기() {
        token();
        Map<String, Object> m = mail(later(), List.of(to("a@x.co.kr", "가")));
        m.remove("scheduledAt");

        JsonNode res = post("/send-reservations", m);
        assertThat(res.path("success").asBoolean()).as("%s", res).isTrue();
        assertThat(res.path("data").path("immediate").asBoolean())
                .as("예약 목록에서 구분해 보여 줄 수 있어야 한다").isTrue();
    }

    @Test
    @DisplayName("★★같은 열쇠로 또 보내면 **두 번 등록되지 않는다** — 응답이 끊겨 다시 눌러도 한 번만 나간다")
    void 같은_요청열쇠는_한_번만() {
        token();
        Map<String, Object> m = mail(later(), List.of(to("a@x.co.kr", "가")));
        m.put("requestKey", "key-" + System.nanoTime());

        JsonNode first = post("/send-reservations", m);
        JsonNode second = post("/send-reservations", m);

        assertThat(first.path("success").asBoolean()).as("%s", first).isTrue();
        assertThat(second.path("success").asBoolean()).as("%s", second).isTrue();
        assertThat(second.path("data").path("id").asLong())
                .as("‼️다른 id 가 나오면 같은 메일이 두 번 나간다")
                .isEqualTo(first.path("data").path("id").asLong());
    }

    @Test
    @DisplayName("★★보내다 죽어도 **이미 보낸 줄은 다시 안 보낸다** — 되돌린 뒤 앞서 보낸 것이 또 나가면 안 된다")
    void 되돌려도_보낸_줄은_건너뛴다() {
        token();
        long id = post("/send-reservations", mail(later(), List.of(
                to("a@x.co.kr", "가"), to("b@x.co.kr", "나"), to("c@x.co.kr", "다"))))
                .path("data").path("id").asLong();

        // 셋 중 하나만 보낸 상태를 만든다(= 보내다 죽은 모양).
        List<Long> targetIds = new ArrayList<>();
        txRun(() -> targetRepository.findByReservationIdOrderByIdAsc(id)
                .forEach(t -> targetIds.add(t.getId())));
        txRun(() -> targetRepository.findById(targetIds.get(0)).orElseThrow().sent());

        assertThat(claim(id, "server-죽은놈")).isEqualTo(1);
        txRun(() -> repository.findById(id).orElseThrow().releaseClaim());

        // 다시 집어서 준비하면 — 보낸 줄은 빠져 있어야 한다.
        assertThat(claim(id, "server-다음놈")).isEqualTo(1);
        SendReservationStep.Prepared p = step.prepare(id);

        assertThat(p).isNotNull();
        assertThat(p.targetIds())
                .as("‼️여기에 이미 보낸 줄이 들어 있으면 그 사람에게 두 번 간다")
                .doesNotContain(targetIds.get(0))
                .containsExactlyInAnyOrder(targetIds.get(1), targetIds.get(2));
    }

    @Test
    @DisplayName("‼️나간 건(발송중)은 수정·취소를 거부한다 — 보낸 내용과 기록이 달라진다")
    void 발송중은_손대지_못한다() {
        token();
        long id = post("/send-reservations", mail(later(), List.of(to("a@x.co.kr", "가"))))
                .path("data").path("id").asLong();
        assertThat(claim(id, "server-x")).isEqualTo(1);

        assertThat(put("/send-reservations/" + id, mail(later(), List.of(to("a@x.co.kr", "가"))))
                .path("error").path("message").asText()).contains("발송중");
        assertThat(del("/send-reservations/" + id)
                .path("error").path("message").asText()).contains("발송중");
    }
}
