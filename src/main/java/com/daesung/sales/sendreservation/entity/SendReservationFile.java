package com.daesung.sales.sendreservation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * 예약발송 첨부 한 개.
 *
 * <p>‼️<b>문자는 이미지 1개</b>만 나간다(알리고 제약). 이메일은 여러 개 된다.
 * 그 검사는 등록할 때 서비스가 한다.
 *
 * <p>‼️<b>파일 내용을 DB 에 담는다. 서버 폴더에 두지 않는다.</b>
 * 배포가 도커라 <b>재배포 때 로컬 파일이 사라진다.</b> 예약발송은 미래 시각에 보내는 기능이라
 * 재시작 한 번에 첨부가 날아가고 <b>첨부 없는 메일이 나간다.</b>
 * (거래처 문서 보관함도 같은 이유로 DB 에 담는다 — 외부 스토리지 설정이 아직 없다)
 *
 * <p>★보낸 뒤 보관 기간이 지나면 <b>내용만 비우고 줄은 남긴다</b> —
 * "무엇을 붙여 보냈는지"는 기록으로 남아야 한다.
 */
@Entity
@Table(name = "send_reservation_file")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SendReservationFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", nullable = false)
    private SendReservation reservation;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @org.hibernate.annotations.JdbcTypeCode(java.sql.Types.VARBINARY)
    @Column(name = "content", nullable = false)
    private byte[] content;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "content_type", length = 120)
    private String contentType;

    @Column(name = "purged_at")
    private LocalDateTime purgedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    private SendReservationFile(String fileName, byte[] content, String contentType) {
        this.fileName = fileName;
        this.content = content.clone();
        this.sizeBytes = content.length;
        this.contentType = contentType;
        this.createdAt = LocalDateTime.now();
    }

    public static SendReservationFile of(String fileName, byte[] content, String contentType) {
        return new SendReservationFile(fileName, content, contentType);
    }

    /** ‼️배열을 그대로 내보내면 밖에서 고칠 수 있다 — 복사해 준다. */
    public byte[] content() {
        return content == null ? new byte[0] : content.clone();
    }

    /** 보관 기간이 지나 내용만 비운다. <b>줄은 남긴다</b> — 무엇을 보냈는지가 기록이다. */
    public void purge() {
        this.content = new byte[0];
        this.purgedAt = LocalDateTime.now();
    }

    void bind(SendReservation reservation) {
        this.reservation = reservation;
    }
}
