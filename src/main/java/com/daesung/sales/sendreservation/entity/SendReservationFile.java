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
 * <p>★파일은 DB 가 아니라 <b>서버 폴더</b>에 둔다 — 예약 건마다 한 폴더.
 * 보낸 뒤 일정 기간이 지나면 정리하는 임시 보관이라 <b>백업 대상이 아니다.</b>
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

    @Column(name = "stored_path", nullable = false, length = 500)
    private String storedPath;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "content_type", length = 120)
    private String contentType;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    private SendReservationFile(String fileName, String storedPath, long sizeBytes, String contentType) {
        this.fileName = fileName;
        this.storedPath = storedPath;
        this.sizeBytes = sizeBytes;
        this.contentType = contentType;
        this.createdAt = LocalDateTime.now();
    }

    public static SendReservationFile of(String fileName, String storedPath,
                                         long sizeBytes, String contentType) {
        return new SendReservationFile(fileName, storedPath, sizeBytes, contentType);
    }

    void bind(SendReservation reservation) {
        this.reservation = reservation;
    }
}
