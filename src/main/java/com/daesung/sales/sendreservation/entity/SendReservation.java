package com.daesung.sales.sendreservation.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 예약발송 한 건. 근거: 연구소 요구 — "PC 가 꺼져 있거나 프로그램이 닫혀 있어도 발송".
 *
 * <p>★발송 수단은 <b>이미 쓰고 있는 것</b>을 그대로 쓴다(이메일 SES · 문자 알리고).
 * 새로 만드는 것은 "때가 되면 서버가 대신 누른다" 하나뿐이다.
 *
 * <p>‼️<b>서버가 둘이다</b>(운영·시험, 같은 배포). 한 건을 둘이 집으면 두 번 나간다 →
 * {@code PENDING → SENDING} 조건부 UPDATE 로 먼저 집은 쪽만 가져간다.
 */
@Entity
@Table(name = "send_reservation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SendReservation {

    /** 문자 본문 상한 — 알리고 제약(2000byte). 화면도 같은 값으로 막는다. */
    public static final int SMS_BODY_MAX = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SendChannel channel;

    @Column(length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(nullable = false, length = 100)
    private String sender;

    @Column(name = "sender_name", length = 100)
    private String senderName;

    @Column(name = "scheduled_at", nullable = false)
    private LocalDateTime scheduledAt;

    /** 바로 보내기로 들어온 건 — 예약 목록에서 구분해 보여 준다. */
    @Column(nullable = false)
    private boolean immediate;

    /**
     * ‼️<b>중복 등록을 막는 열쇠.</b> 서버에 들어갔는데 응답이 끊기면 담당자는
     * 보냈는지 모르고 다시 누른다 → <b>같은 메일이 두 번 나간다.</b>
     * 화면이 만든 열쇠를 함께 받아 두면 같은 열쇠로 또 와도 이미 받은 건을 돌려준다.
     */
    @Column(name = "request_key", length = 64)
    private String requestKey;

    /**
     * 보낸 PC 이름·윈도 사용자.
     *
     * <p>★연구소는 <b>DSRE 아이디 하나를 여러 분이 같이</b> 쓴다. 발송 계정도 하나뿐이라
     * 「누가」가 공용 아이디로만 남아서, 되짚을 실마리로 이 값을 함께 받는다.
     *
     * <p>‼️<b>화면이 적어 보내는 값</b>이라 서버가 검증한 신원이 아니다 —
     * "누구인지"를 가리는 근거로 쓰지 말 것.
     */
    @Column(name = "sent_from", length = 100)
    private String sentFrom;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private SendReservationStatus status;

    @Column(name = "claimed_by", length = 60)
    private String claimedBy;

    @Column(name = "claimed_at")
    private LocalDateTime claimedAt;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "total_count", nullable = false)
    private int totalCount;

    @Column(name = "sent_count", nullable = false)
    private int sentCount;

    @Column(name = "fail_count", nullable = false)
    private int failCount;

    @Column(name = "blocked_count", nullable = false)
    private int blockedCount;

    @Column(name = "fail_reason", length = 500)
    private String failReason;

    @Column(name = "created_by", nullable = false, length = 50)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "canceled_by", length = 50)
    private String canceledBy;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    // ★목록 조회에서 건마다 따로 읽지 않게 묶어 읽는다(N+1 방지).
    @org.hibernate.annotations.BatchSize(size = 50)
    @OneToMany(mappedBy = "reservation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id asc")
    private List<SendReservationTarget> targets = new ArrayList<>();

    @org.hibernate.annotations.BatchSize(size = 50)
    @OneToMany(mappedBy = "reservation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id asc")
    private List<SendReservationFile> files = new ArrayList<>();

    private SendReservation(SendChannel channel, String title, String body,
                            String sender, String senderName, LocalDateTime scheduledAt,
                            boolean immediate, String requestKey, String sentFrom, String actor) {
        this.channel = channel;
        this.title = title;
        this.body = body;
        this.sender = sender;
        this.senderName = senderName;
        this.scheduledAt = scheduledAt;
        this.immediate = immediate;
        this.requestKey = requestKey;
        this.sentFrom = sentFrom;
        this.status = SendReservationStatus.PENDING;
        this.createdBy = actor;
        this.createdAt = LocalDateTime.now();
    }

    public static SendReservation of(SendChannel channel, String title, String body,
                                     String sender, String senderName, LocalDateTime scheduledAt,
                                     boolean immediate, String requestKey, String sentFrom,
                                     String actor) {
        return new SendReservation(channel, title, body, sender, senderName,
                scheduledAt, immediate, requestKey, sentFrom, actor);
    }

    /** 수신처를 더한다. {@code totalCount} 는 항상 목록과 같게 둔다 — 두 값이 갈리면 화면이 거짓말을 한다. */
    public void addTarget(SendReservationTarget t) {
        t.bind(this);
        targets.add(t);
        totalCount = targets.size();
    }

    public void addFile(SendReservationFile f) {
        f.bind(this);
        files.add(f);
    }

    /**
     * 내용을 고친다(예약 목록의 [수정]).
     *
     * <p>‼️<b>대기 상태에서만</b> 부른다 — 나간 뒤에 고치면 보낸 것과 기록이 달라진다.
     * 상태 검사는 서비스가 한다(여기서 또 던지면 사유가 두 곳에 갈린다).
     */
    public void edit(String title, String body, String sender, String senderName,
                     LocalDateTime scheduledAt, String actor) {
        this.title = title;
        this.body = body;
        this.sender = sender;
        this.senderName = senderName;
        this.scheduledAt = scheduledAt;
        this.updatedBy = actor;
        this.updatedAt = LocalDateTime.now();
    }

    /** 수신처를 통째로 갈아 끼운다(수정에서 발송 목록을 다시 고른 경우). */
    public void replaceTargets(List<SendReservationTarget> newTargets) {
        targets.clear();
        newTargets.forEach(this::addTarget);
        totalCount = targets.size();
    }

    public void replaceFiles(List<SendReservationFile> newFiles) {
        files.clear();
        newFiles.forEach(this::addFile);
    }

    public void cancel(String actor) {
        this.status = SendReservationStatus.CANCELED;
        this.canceledBy = actor;
        this.canceledAt = LocalDateTime.now();
    }

    /** 발송기가 집어 갔다. 조건부 UPDATE 가 성공한 뒤에 부른다. */
    public void startSending(String host) {
        this.status = SendReservationStatus.SENDING;
        this.claimedBy = host;
        this.claimedAt = LocalDateTime.now();
        this.startedAt = LocalDateTime.now();
    }

    /** 다 돌았다. 일부가 실패해도 <b>완료</b>다 — 건별 사유는 수신처에 남는다. */
    public void finish(int sent, int fail, int blocked) {
        this.sentCount = sent;
        this.failCount = fail;
        this.blockedCount = blocked;
        this.status = SendReservationStatus.DONE;
        this.finishedAt = LocalDateTime.now();
    }

    /** 준비 단계에서 통째로 못 보냈다. */
    public void fail(String reason) {
        this.status = SendReservationStatus.FAILED;
        this.failReason = reason;
        this.finishedAt = LocalDateTime.now();
    }

    /** 집어 간 뒤 서버가 죽은 건을 되돌린다(다음 차례에 다시 집어 간다). */
    public void releaseClaim() {
        this.status = SendReservationStatus.PENDING;
        this.claimedBy = null;
        this.claimedAt = null;
        this.startedAt = null;
    }
}
