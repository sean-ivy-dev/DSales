package com.daesung.sales.sendreservation.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 문자 발송 — 알리고.
 *
 * <p>★<b>DSRE2 가 지금 쓰는 그 길</b>이다. 새 업체를 들이지 않았다.
 *
 * <p>‼️<b>계정 정보는 설정값으로 받는다.</b> DSRE2 는 소스에 적어 두어 설치된 모든 PC 에
 * 함께 깔리는 문제가 있었다(12/23 교체 대상). 서버로 옮기면서 그 자리를 없앤다 —
 * <b>코드에 적지 않는다.</b>
 *
 * <p>‼️<b>서버에서 나가는 IP 를 알리고에 등록해야 한다.</b> 지금까지는 담당자 PC 에서
 * 나갔다. 운영·시험 <b>두 서버 모두</b> 등록해야 한다(같은 배포가 양쪽에 올라간다).
 */
@Slf4j
@Component
public class AligoClient {

    private static final String SEND_URL = "https://apis.aligo.in/send/";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final String userId;
    private final String key;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    public AligoClient(@Value("${daesung.aligo.user-id:}") String userId,
                       @Value("${daesung.aligo.key:}") String key) {
        this.userId = userId;
        this.key = key;
    }

    /** 지금 보낼 수 있는 상태인지. 설정이 비면 보내지 않는다. */
    public boolean usable() {
        return !userId.isBlank() && !key.isBlank();
    }

    /**
     * 문자 한 통.
     *
     * @param testMode ‼️켜면 <b>실제로 나가지 않고 과금도 없다</b>. 시험 서버에서 켠다
     * @return 성공이면 {@code null}, 실패면 사유
     */
    public String send(String sender, String title, String body,
                       String receiver, Path image, boolean testMode) {
        if (!usable()) {
            return "문자 발송 계정이 설정되지 않았습니다(daesung.aligo.user-id·key).";
        }
        String boundary = "----daesung" + System.nanoTime();
        List<byte[]> parts = new ArrayList<>();

        text(parts, boundary, "user_id", userId);
        text(parts, boundary, "key", key);
        text(parts, boundary, "sender", sender);
        text(parts, boundary, "receiver", receiver);
        text(parts, boundary, "msg", body);
        if (title != null && !title.isBlank()) {
            // 제목을 넣으면 LMS·MMS 로 나간다(지금 발송 화면과 같다).
            text(parts, boundary, "title", title);
        }
        // ★예약 칸은 비운다 — 우리 서버가 때를 맞춰 보내므로 알리고 예약을 쓰지 않는다.
        //   두 곳에 예약이 생기면 취소·결과 확인이 갈린다(PM 확정 2026-12-07).
        text(parts, boundary, "rdate", "");
        text(parts, boundary, "rtime", "");
        text(parts, boundary, "testmode_yn", testMode ? "Y" : "N");

        if (image != null) {
            try {
                byte[] bytes = Files.readAllBytes(image);
                // 경로가 루트면 파일명이 없을 수 있다 — 그때는 이름을 지어 보낸다.
                Path fileName = image.getFileName();
                String name = (fileName == null) ? "image" : fileName.toString();
                file(parts, boundary, "image", name, bytes);
            } catch (IOException e) {
                return "첨부 이미지를 읽지 못했습니다: " + e.getMessage();
            }
        }
        parts.add(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(SEND_URL))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArrays(parts))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (res.statusCode() / 100 != 2) {
                return "문자 발송 실패(HTTP " + res.statusCode() + ")";
            }
            // 알리고는 result_code 가 1 이상이면 성공이다.
            String bodyText = res.body() == null ? "" : res.body();
            if (bodyText.contains("\"result_code\":1") || bodyText.contains("\"result_code\":\"1\"")) {
                return null;
            }
            return "문자 발송 실패: " + cut(bodyText);
        } catch (IOException e) {
            return "문자 발송 중 통신 오류: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "문자 발송이 중단되었습니다.";
        }
    }

    private static void text(List<byte[]> parts, String boundary, String name, String value) {
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n";
        parts.add(head.getBytes(StandardCharsets.UTF_8));
        parts.add((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
        parts.add("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static void file(List<byte[]> parts, String boundary, String name,
                             String filename, byte[] content) {
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n";
        parts.add(head.getBytes(StandardCharsets.UTF_8));
        parts.add(content);
        parts.add("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static String cut(String s) {
        String one = s.replace("\r", " ").replace("\n", " ").trim();
        return one.length() > 200 ? one.substring(0, 200) + "..." : one;
    }
}
