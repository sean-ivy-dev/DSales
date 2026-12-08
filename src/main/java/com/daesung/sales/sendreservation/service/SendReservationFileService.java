package com.daesung.sales.sendreservation.service;

import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import com.daesung.sales.sendreservation.config.SendReservationProperties;
import com.daesung.sales.sendreservation.entity.SendChannel;
import com.daesung.sales.sendreservation.entity.SendReservation;
import com.daesung.sales.sendreservation.entity.SendReservationFile;
import com.daesung.sales.sendreservation.repository.SendReservationRepository;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 예약발송 첨부 — 올리기 · 지우기 · 보관 기간 지난 것 비우기.
 *
 * <p>‼️<b>파일 내용은 DB 에 담는다.</b> 배포가 도커라 서버 폴더에 두면 <b>재배포 때 사라진다</b> —
 * 예약발송은 미래 시각에 보내므로 재시작 한 번에 첨부가 날아가고 <b>첨부 없는 메일이 나간다.</b>
 * (거래처 문서 보관함도 같은 이유로 DB 에 담는다)
 */
@Service
@RequiredArgsConstructor
public class SendReservationFileService {

    private final SendReservationRepository repository;
    private final SendReservationProperties properties;

    @Transactional
    public void add(Long reservationId, MultipartFile file) {
        SendReservation r = repository.findById(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "예약을 찾을 수 없습니다. id=" + reservationId));

        if (!r.getStatus().editable()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "지금은 첨부를 바꿀 수 없습니다(현재 상태: " + r.getStatus().label() + ")."
                            + " 대기 중인 예약만 바꿀 수 있습니다.");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "빈 파일은 올릴 수 없습니다.");
        }
        long maxBytes = properties.attachmentMaxMb() * 1024L * 1024L;
        if (file.getSize() > maxBytes) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE,
                    "첨부는 " + properties.attachmentMaxMb() + "MB 까지 올릴 수 있습니다.");
        }
        // ‼️문자는 이미지 1개만 나간다(알리고 제약). 두 개째를 조용히 버리면
        //   담당자는 둘 다 간 줄 안다 — 여기서 막고 사유를 알린다.
        if (r.getChannel() == SendChannel.SMS && !r.getFiles().isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "문자는 이미지 1개만 보낼 수 있습니다. 올린 파일을 지우고 다시 올려 주세요.");
        }

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "파일을 읽지 못했습니다: " + e.getMessage());
        }
        r.addFile(SendReservationFile.of(safeName(file.getOriginalFilename()),
                content, file.getContentType()));
    }

    @Transactional
    public void remove(Long reservationId, Long fileId) {
        SendReservation r = repository.findById(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "예약을 찾을 수 없습니다. id=" + reservationId));

        if (!r.getStatus().editable()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "지금은 첨부를 바꿀 수 없습니다(현재 상태: " + r.getStatus().label() + ").");
        }
        boolean removed = r.getFiles().removeIf(f -> f.getId() != null && f.getId().equals(fileId));
        if (!removed) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "첨부를 찾을 수 없습니다. id=" + fileId);
        }
    }

    /**
     * 보관 기간이 지난 첨부의 <b>내용만 비운다</b>. 배치가 하루 한 번 부른다.
     *
     * <p>★<b>줄은 남긴다</b> — "무엇을 붙여 보냈는지"는 기록으로 남아야 한다.
     * 내용만 비우고 비운 시각을 적는다.
     *
     * @return 비운 첨부 수
     */
    @Transactional
    public int purgeOld() {
        LocalDateTime before = LocalDateTime.now().minusDays(properties.attachmentKeepDays());
        List<SendReservation> done = repository.findFinishedBefore(before);

        int n = 0;
        for (SendReservation r : done) {
            for (SendReservationFile f : r.getFiles()) {
                if (f.getPurgedAt() == null && f.getSizeBytes() > 0) {
                    f.purge();
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * 파일명에서 경로를 떼어 낸다.
     *
     * <p>‼️올린 쪽이 보낸 이름을 그대로 믿지 않는다 — {@code ../} 가 섞여 올 수 있다.
     * 지금은 DB 에 담아 경로로 쓰이지 않지만, 나중에 S3·폴더로 바꿀 때
     * 이 자리가 비어 있으면 그대로 구멍이 된다.
     */
    static String safeName(String original) {
        if (original == null || original.isBlank()) {
            return "첨부파일";
        }
        String name = original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replace("\r", "").replace("\n", "").trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return "첨부파일";
        }
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }
}
