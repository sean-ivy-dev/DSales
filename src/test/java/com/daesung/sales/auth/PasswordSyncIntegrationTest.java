package com.daesung.sales.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.HttpMethod;

/**
 * 비밀번호 맞추기(로그인 없이) — ‼️<b>열려 있는 길</b>이라 막는 것들을 못박아 둔다.
 *
 * <p>★연구소는 DSRE 아이디 하나를 여러 분이 함께 쓴다. 이 길은 「비밀번호가 안 맞아
 * 로그인이 안 되는 상황」을 푸는 것이고, 인증 없이 열려 있다. 그래서
 * <b>「발송」 역할만 · 지금 비밀번호를 알아야 · 잠기지 않는다</b>를 시험으로 고정한다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("비밀번호 맞추기(로그인 없이) 통합테스트")
class PasswordSyncIntegrationTest extends IntegrationTestSupport {

    private String sendUser;
    private String salesUser;

    @BeforeAll
    void seed() {
        long n = System.nanoTime();                 // ★실행별 고유 — 두 번째 실행에서 깨지지 않게
        sendUser = "send-" + n;
        salesUser = "sales-" + n;
        create(sendUser, "SEND");
        create(salesUser, "SALES");
    }

    private void create(String username, String role) {
        exchangeRaw(HttpMethod.POST, "/auth/users", Map.of(
                "username", username, "password", "Temp1234!", "name", username, "role", role),
                token(), null);
    }

    private int sync(String username, String current, String next) {
        return exchangeRaw(HttpMethod.POST, "/auth/sync-password", Map.of(
                "username", username, "currentPassword", current, "newPassword", next),
                null, null).getStatusCode().value();
    }

    private int login(String username, String password) {
        return exchangeRaw(HttpMethod.POST, "/auth/login",
                Map.of("username", username, "password", password), null, null)
                .getStatusCode().value();
    }

    @Test
    @DisplayName("★「발송」 역할은 로그인 없이 비밀번호를 맞출 수 있다 — 맞춘 뒤 새 비밀번호로 로그인된다")
    void 발송역할_맞추기() {
        assertThat(sync(sendUser, "Temp1234!", "Dsre5678!")).isEqualTo(200);

        assertThat(login(sendUser, "Dsre5678!"))
                .as("맞춘 비밀번호로 로그인돼야 한다").isEqualTo(200);
        assertThat(login(sendUser, "Temp1234!"))
                .as("‼️옛 비밀번호로는 더 안 돼야 한다").isNotEqualTo(200);
    }

    @Test
    @DisplayName("‼️「발송」이 아닌 역할은 거부 — 이 길로 남의 계정 비밀번호를 바꿀 수 없다")
    void 다른역할은_거부() {
        assertThat(sync(salesUser, "Temp1234!", "Hacked12!"))
                .as("영업 계정이 이 길로 바뀌면 안 된다").isNotEqualTo(200);

        assertThat(login(salesUser, "Temp1234!"))
                .as("비밀번호가 그대로여야 한다").isEqualTo(200);
    }

    @Test
    @DisplayName("‼️지금 비밀번호를 모르면 거부 — 그리고 **없는 아이디와 같은 문구**로 거절한다")
    void 비밀번호_틀리면_거부_그리고_구분불가() {
        var wrongPw = exchangeRaw(HttpMethod.POST, "/auth/sync-password", Map.of(
                "username", sendUser, "currentPassword", "WrongPw1!", "newPassword", "Nope1234!"),
                null, null);
        var noUser = exchangeRaw(HttpMethod.POST, "/auth/sync-password", Map.of(
                "username", "nobody-" + System.nanoTime(),
                "currentPassword", "WrongPw1!", "newPassword", "Nope1234!"),
                null, null);

        assertThat(wrongPw.getStatusCode().value()).isNotEqualTo(200);
        assertThat(noUser.getStatusCode().value()).isNotEqualTo(200);
        assertThat(wrongPw.getStatusCode()).isEqualTo(noUser.getStatusCode());
        // ‼️문구가 다르면 바깥에서 **아이디가 있는지 가려낼 수 있다.**
        assertThat(wrongPw.getBody()).isEqualTo(noUser.getBody());
    }

    @Test
    @DisplayName("‼️여러 번 틀려도 **잠기지 않는다** — 공용 계정이라 잠그면 연구소 전체가 멈춘다")
    void 여러번_틀려도_잠기지_않는다() {
        String user = "lock-" + System.nanoTime();
        create(user, "SEND");

        for (int i = 0; i < 3; i++) {
            assertThat(sync(user, "WrongPw1!", "Nope1234!")).isNotEqualTo(200);
        }
        // 틀린 뒤에도 **맞는 비밀번호면 통한다**(잠김이 아니라 지연일 뿐).
        assertThat(sync(user, "Temp1234!", "Dsre5678!"))
                .as("‼️잠겼다면 여기서 막힌다 — 잠기지 않아야 한다").isEqualTo(200);
        assertThat(login(user, "Dsre5678!")).isEqualTo(200);
    }

    @Test
    @DisplayName("★맞춘 뒤에도 「발송」 계정은 예약발송만 쓴다 — 다른 화면은 막힌다")
    void 발송역할은_예약발송만() throws Exception {
        String user = "scope-" + System.nanoTime();
        create(user, "SEND");
        sync(user, "Temp1234!", "Dsre5678!");

        var resp = exchangeRaw(HttpMethod.POST, "/auth/login",
                Map.of("username", user, "password", "Dsre5678!"), null, null);
        String bearer = om.readTree(resp.getBody()).path("data").path("accessToken").asText();

        assertThat(exchangeRaw(HttpMethod.GET, "/send-reservations?size=1", null, bearer, null)
                .getStatusCode().value())
                .as("예약발송은 돼야 한다").isEqualTo(200);
        assertThat(exchangeRaw(HttpMethod.GET, "/audit/access-log", null, bearer, null)
                .getStatusCode().value())
                .as("‼️관리자 화면은 막혀야 한다").isEqualTo(403);
    }
}
