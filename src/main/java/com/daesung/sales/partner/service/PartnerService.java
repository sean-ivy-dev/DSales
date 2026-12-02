package com.daesung.sales.partner.service;

import com.daesung.sales.audit.entity.MasterEntityType;
import com.daesung.sales.audit.service.MasterChangeLogService;
import com.daesung.sales.common.code.MasterCodes;
import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import com.daesung.sales.common.response.PageResponse;
import com.daesung.sales.partner.dto.CollateralExpiryResponse;
import com.daesung.sales.partner.dto.PartnerCreateRequest;
import com.daesung.sales.partner.dto.PartnerResponse;
import com.daesung.sales.partner.dto.PartnerUpdateRequest;
import com.daesung.sales.partner.entity.Partner;
import com.daesung.sales.partner.repository.PartnerRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.Map;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class PartnerService {

    private final PartnerRepository partnerRepository;
    private final MasterChangeLogService masterChangeLogService;

    /**
     * 담보 만기 알림: 기준일 대비 담보 만기일이 withinDays 이내(또는 이미 만료)인 거래처.
     *
     * <p>정렬은 <b>만료(EXPIRED) 먼저, 그 다음 임박(IMMINENT)</b>이고 각 묶음 안에서는 만기일 순이다.
     * 근거: 발주처 확정(자료요청서 3-2(바)) — "만기 경과 건은 빨간색 표시 후 <b>별도 목록으로 쏘팅</b>".
     * 만기일 순으로만 두면 이미 지난 건이 목록 위쪽에 섞여, 아직 시간이 있는 건과 구분이 안 된다.
     */
    public CollateralExpiryResponse collateralExpiry(LocalDate asOf, int withinDays) {
        LocalDate reference = (asOf != null) ? asOf : LocalDate.now();
        LocalDate threshold = reference.plusDays(withinDays);
        List<CollateralExpiryResponse.Row> rows =
                partnerRepository.findByAssureExpiryLessThanEqualOrderByAssureExpiryAsc(threshold).stream()
                        .map(p -> {
                            long days = ChronoUnit.DAYS.between(reference, p.getAssureExpiry());
                            String status = (days < 0) ? "EXPIRED" : "IMMINENT";
                            return new CollateralExpiryResponse.Row(p.getId(), p.getCode(), p.getName(),
                                    p.getAssureExpiry(), p.getAssureAmount(), days, status);
                        })
                        // 만료분을 앞으로(경과일이 큰 순), 그 뒤에 임박분(만기일 가까운 순).
                        .sorted(Comparator
                                .comparing((CollateralExpiryResponse.Row r) -> !"EXPIRED".equals(r.status()))
                                .thenComparing(CollateralExpiryResponse.Row::assureExpiry))
                        .toList();
        return new CollateralExpiryResponse(reference, withinDays, rows);
    }

    /**
     * 거래처 목록. 레거시 거래처관리와 동일하게 <b>거래중(만료일 없음)만 기본 노출</b>하고,
     * includeExpired=true면 만료된 거래처까지 보여준다(화면의 '만료된 거래처 포함' 체크박스).
     * 근거: 거래처관리.vb — {@code where len(endDate) = 0} / {@code >= 0} 분기.
     */
    public PageResponse<PartnerResponse> findAll(String keyword, boolean includeExpired, Pageable pageable) {
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        return PageResponse.of(partnerRepository.search(kw, includeExpired, pageable)
                .map(PartnerResponse::from));
    }

    /**
     * 거래처코드 일괄 조회(2026-09-28 화면 정리안 — 좌측 목록에 코드 붙여넣기).
     *
     * <p>★공백·빈 값을 걸러 낸다. 붙여넣기는 줄바꿈·쉼표·따옴표가 섞여 들어오고,
     * 빈 문자열이 그대로 조건에 들어가면 {@code IN ('')} 이 되어 아무것도 안 나온다.
     *
     * <p>★중복도 정리한다 — 같은 코드를 두 번 붙여넣어도 거래처가 두 줄로 보이면 안 된다.
     */
    public java.util.List<PartnerResponse> findByCodes(java.util.List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return java.util.List.of();
        }
        java.util.LinkedHashSet<String> cleaned = new java.util.LinkedHashSet<>();
        for (String c : codes) {
            if (c != null && !c.isBlank()) {
                cleaned.add(c.trim());
            }
        }
        if (cleaned.isEmpty()) {
            return java.util.List.of();
        }
        return partnerRepository.findByCodeIn(cleaned).stream()
                .map(PartnerResponse::from)
                .toList();
    }

    public PartnerResponse findById(Long id) {
        return PartnerResponse.from(getOrThrow(id));
    }

    /**
     * 거래처 사용 중지(논리삭제). 물리삭제는 하지 않는다 — 사유는 {@link Partner#discontinue}.
     *
     * <p>★삭제 경로가 아예 없어서 잘못 만든 거래처를 목록에서 치울 방법이 없었다
     * (2026-09-13 점검). 화면에 [삭제] 버튼은 있는데 부를 API가 없었다.
     */
    @Transactional
    public void discontinue(Long id) {
        Partner partner = getOrThrow(id);
        partner.discontinue(LocalDate.now());
        masterChangeLogService.recordDiff(MasterEntityType.PARTNER, partner.getId(), partner.getCode(),
                java.util.Map.of("endDate", ""), partner.auditSnapshot());
    }

    @Transactional
    public PartnerResponse create(PartnerCreateRequest req) {
        partnerRepository.findByCode(req.code()).ifPresent(p -> {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "이미 존재하는 거래처코드: " + req.code());
        });
        Partner partner = Partner.create(req.code(), req.name(), req.type());
        partner.applyNames(req.cityName(), req.name1(), req.region(), MasterCodes.clientCategory(req.clientCategory()));
        partner.updateContact(req.bossId(), req.tel1(), req.tel2(), req.cellPhone(), req.fax(),
                req.zip(), req.zone2(), req.startDate(), req.endDate());
        // 등록 시점에 사업자정보도 함께 받는다 — 비워 두면 계산서·거래명세서가 빈 칸으로 나간다.
        partner.updateTaxInfo(req.bizNo(), req.bossName(), req.addr1(), req.addr2(),
                req.bizStatus(), req.bizItem(), req.email1(), req.email2());
        // ★담보도 여기서 저장한다. 예전엔 수정에만 있어서, 신규 등록 화면에 입력란이 있는데도
        //   값이 조용히 버려졌다 — 담보가 비면 외상매출현황의 비율·경고등급이 통째로 안 나온다.
        partner.updateCredit(req.assureAmount(), req.assureExpiry(), req.assureNote());
        return PartnerResponse.from(partnerRepository.save(partner));
    }

    /**
     * 거래처 수정. 바뀐 필드는 <b>변경이력에 남는다</b>(발주처 확정 3-1 라).
     *
     * <p>스냅샷은 반드시 <b>수정 전에</b> 뜬다 — JPA 영속 엔티티라 값을 바꾼 뒤 뜨면
     * before와 after가 같은 것을 가리켜 변경이 전혀 잡히지 않는다.
     */
    @Transactional
    public PartnerResponse update(Long id, PartnerUpdateRequest req) {
        Partner partner = getOrThrow(id);
        // ★거래처 수정은 **전체 교체**다 — 일부만 보내면 나머지가 지워진다.
        //   그래서 동시 수정이 특히 위험하다(실제로 부산지사 내용을 날린 적이 있다).
        //   읽을 때 받은 버전을 보내 준 호출만 보호한다(안 보내면 기존 동작).
        com.daesung.sales.common.idempotency.VersionGuard.check(
                req.version(), partner.getVersion(), "거래처");
        Map<String, String> before = partner.auditSnapshot();
        // ★거래처구분은 **세 가지를 가른다**(발주처 A 가안, PM 2026-12-02).
        //   ‼️`MasterCodes.clientCategory` 가 **빈 문자열도 null 로** 바꾸기 때문에
        //     그대로 넘기면 「안 보냄」과 「지워 달라」를 구분할 수 없다.
        //     그러면 지우는 길이 사라진다 — 여기서 먼저 가른다.
        //       null   → 안 보냄  → 기존 값 유지
        //       ""     → 지워 달라 → 비운다
        //       그 밖  → 그 값으로
        String category = (req.clientCategory() == null) ? null
                : req.clientCategory().isBlank() ? "" : MasterCodes.clientCategory(req.clientCategory());
        partner.update(req.name(), req.cityName(), req.name1(), req.region(), category, req.type());
        partner.updateCredit(req.assureAmount(), req.assureExpiry(), req.assureNote());
        partner.updateTaxInfo(req.bizNo(), req.bossName(), req.addr1(), req.addr2(),
                req.bizStatus(), req.bizItem(), req.email1(), req.email2());
        partner.updateContact(req.bossId(), req.tel1(), req.tel2(), req.cellPhone(), req.fax(),
                req.zip(), req.zone2(), req.startDate(), req.endDate());
        masterChangeLogService.recordDiff(MasterEntityType.PARTNER, partner.getId(), partner.getCode(),
                before, partner.auditSnapshot());
        return PartnerResponse.from(partner);
    }

    private Partner getOrThrow(Long id) {
        return partnerRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "거래처가 없습니다. id=" + id));
    }

    /** 쓰이는 지역 목록(선택용). 마스터가 아니라 사용 중인 값의 집계다. */
    @Transactional(readOnly = true)
    public java.util.List<java.util.Map<String, Object>> usedRegions() {
        return partnerRepository.findUsedRegions().stream()
                .map(u -> java.util.Map.<String, Object>of("value", u.getValue(), "usedCount", u.getUsedCount()))
                .toList();
    }

    /** 쓰이는 관할지역 목록. region과 별개 축이라 따로 낸다. */
    @Transactional(readOnly = true)
    public java.util.List<java.util.Map<String, Object>> usedZones() {
        return partnerRepository.findUsedZones().stream()
                .map(u -> java.util.Map.<String, Object>of("value", u.getValue(), "usedCount", u.getUsedCount()))
                .toList();
    }

}
