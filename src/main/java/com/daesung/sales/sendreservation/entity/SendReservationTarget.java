package com.daesung.sales.sendreservation.entity;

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
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 예약발송의 수신처 한 줄.
 *
 * <p>‼️<b>안 간 줄도 남긴다.</b> 막혔으면 막혔다고, 형식이 아니면 아니라고 사유까지 적는다 —
 * 지금 발송 화면이 "어느 이메일이 왜 빠졌는지"를 보여주는 수준을 그대로 맞춘다.
 */
@Entity
@Table(name = "send_reservation_target")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SendReservationTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", nullable = false)
    private SendReservation reservation;

    @Column(nullable = false, length = 200)
    private String recipient;

    @Column(name = "display_name", length = 200)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private SendTargetStatus status;

    @Column(name = "fail_reason", length = 300)
    private String failReason;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    private SendReservationTarget(String recipient, String displayName) {
        this.recipient = recipient;
        this.displayName = displayName;
        this.status = SendTargetStatus.PENDING;
    }

    public static SendReservationTarget of(String recipient, String displayName) {
        return new SendReservationTarget(recipient, displayName);
    }

    void bind(SendReservation reservation) {
        this.reservation = reservation;
    }

    public void sent() {
        this.status = SendTargetStatus.SENT;
        this.sentAt = LocalDateTime.now();
    }

    public void failed(String reason) {
        this.status = SendTargetStatus.FAILED;
        this.failReason = cut(reason);
    }

    /** ‼️시험 서버에서 허용 수신처 밖이라 보내지 않았다. 사유를 반드시 남긴다. */
    public void blocked() {
        this.status = SendTargetStatus.BLOCKED;
        this.failReason = "시험 서버라 허용된 수신처에만 보냅니다(실제 발송 아님)";
    }

    public void skipped(String reason) {
        this.status = SendTargetStatus.SKIPPED;
        this.failReason = cut(reason);
    }

    /** 사유 칸이 300자다. 넘치면 저장이 통째로 실패하므로 여기서 자른다. */
    private static String cut(String s) {
        if (s == null) {
            return null;
        }
        String one = s.replace("\r", " ").replace("\n", " ").trim();
        return one.length() > 290 ? one.substring(0, 290) + "..." : one;
    }
}
