package com.daesung.sales.material.service;

import com.daesung.sales.common.audit.CurrentAuditor;
import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import com.daesung.sales.common.sequence.SequenceService;
import com.daesung.sales.material.dto.MaterialRequest;
import com.daesung.sales.material.dto.MaterialResponse;
import com.daesung.sales.material.entity.Material;
import com.daesung.sales.material.repository.MaterialRepository;
import com.daesung.sales.product.entity.MaterialType;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 자재 마스터 CRUD(33p 세트구성 탭). 근거: 발주처 구조보완요청안(2026-08-31) —
 * 자재를 BOM에 매번 입력하지 않고 별도 목록에서 관리한다.
 */
@Service
@RequiredArgsConstructor
public class MaterialService {

    /** 생성한 코드가 이미 있을 때 다음 번호로 넘어가는 횟수 상한(과거 수기 등록분 대비). */
    private static final int CODE_RETRY_LIMIT = 50;

    /** 분류코드 앞쪽에서 연도를 읽는 규칙 — `S2027A` · `H2016C` 처럼 영문 1자 + 네 자리. */
    private static final java.util.regex.Pattern CAT_YEAR =
            java.util.regex.Pattern.compile("^[A-Za-z]?(\\d{4})");

    /** 분류가 빈 자재까지 함께 보려면 `catCodes` 에 섞어 보내는 값. */
    public static final String NO_CATEGORY = "__NONE__";

    private final MaterialRepository materialRepository;
    private final CurrentAuditor currentAuditor;
    private final SequenceService sequenceService;
    private final com.daesung.sales.product.repository.ProductRepository productRepository;

    @Transactional(readOnly = true)
    public List<MaterialResponse> search(MaterialType type, Boolean useYn, String keyword,
                                         List<String> catCodes) {
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        List<String> cats = (catCodes == null) ? List.of()
                : catCodes.stream().filter(c -> c != null && !c.isBlank()).map(String::trim).toList();
        boolean withNoCat = cats.contains(NO_CATEGORY);
        List<String> real = cats.stream().filter(c -> !NO_CATEGORY.equals(c)).toList();
        boolean anyCat = cats.isEmpty();
        // ‼️`in :catCodes` 는 빈 목록이면 SQL 이 깨진다 — 자리를 채운다(anyCat 이 true 면 안 쓰인다).
        List<String> bound = real.isEmpty() ? List.of(NO_CATEGORY) : real;
        return materialRepository.search(type, useYn, kw, anyCat, bound, withNoCat).stream()
                .map(MaterialResponse::from)
                .toList();
    }

    /**
     * 자재 분류 선택지. ★<b>도서 분류를 그대로</b> 내리고 맨 위에 <b>「공통」</b>을 붙인다.
     *
     * <p>정렬은 발주처 확정대로 <b>「공통」 → 연도 내림차순 → 연도 없는 것</b>이다 —
     * 담당자가 쓰는 분류는 거의 최신 연도라, 666개를 코드순으로 내리면 2007년부터 훑어야 한다.
     * 연도가 없는 분류(`SET` 같은 것)는 맨 아래로 모은다.
     */
    @Transactional(readOnly = true)
    public List<com.daesung.sales.material.dto.MaterialCategoryOption> categories() {
        List<com.daesung.sales.material.dto.MaterialCategoryOption> rows =
                new java.util.ArrayList<>();
        rows.add(new com.daesung.sales.material.dto.MaterialCategoryOption(
                Material.COMMON_CAT_CODE, Material.COMMON_CAT_NAME, 0L, null));

        List<com.daesung.sales.material.dto.MaterialCategoryOption> fromBooks =
                new java.util.ArrayList<>();
        for (var agg : productRepository.findUsedCategories()) {
            fromBooks.add(new com.daesung.sales.material.dto.MaterialCategoryOption(
                    agg.getCatCode(), agg.getCatName(), agg.getProductCount(), yearOf(agg.getCatCode())));
        }
        // 연도 있는 것(내림차순) 먼저, 그 안에서는 코드순. 연도 없는 것은 뒤로.
        fromBooks.sort(java.util.Comparator
                .comparing((com.daesung.sales.material.dto.MaterialCategoryOption o) -> o.year() == null)
                .thenComparing(o -> o.year() == null ? 0 : -o.year())
                .thenComparing(com.daesung.sales.material.dto.MaterialCategoryOption::catCode));
        rows.addAll(fromBooks);
        return rows;
    }

    /** 분류코드에서 연도를 읽는다. 읽히지 않으면 null(= 목록 맨 아래로 간다). */
    private static Integer yearOf(String catCode) {
        if (catCode == null) {
            return null;
        }
        var m = CAT_YEAR.matcher(catCode);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    /**
     * 분류명을 채운다 — 화면이 코드만 보내도 되게.
     *
     * <p>이름을 함께 보냈으면 그 값을 쓴다(담당자가 본 값과 저장값이 어긋나지 않게).
     * 보내지 않았으면 도서 분류에서 찾고, 그래도 없으면 <b>코드를 그대로</b> 이름에 둔다
     * (도서가 아직 없는 새 분류를 자재에 먼저 붙이는 경우).
     */
    private String resolveCatName(String catCode, String given) {
        if (catCode == null || catCode.isBlank()) {
            return null;
        }
        if (given != null && !given.isBlank()) {
            return given.trim();
        }
        if (Material.COMMON_CAT_CODE.equals(catCode)) {
            return Material.COMMON_CAT_NAME;
        }
        for (var agg : productRepository.findUsedCategories()) {
            if (catCode.equals(agg.getCatCode())) {
                return agg.getCatName();
            }
        }
        return catCode;
    }

    @Transactional
    public MaterialResponse create(MaterialRequest req) {
        Material m = Material.create(nextCode(), req.name(), req.materialType(), req.memo());
        if (Boolean.FALSE.equals(req.useYn())) {
            m.update(null, null, false, req.memo());
        }
        m.changeCategory(req.catCode(), resolveCatName(req.catCode(), req.catName()));
        return MaterialResponse.from(materialRepository.save(m));
    }

    /**
     * 자재코드를 서버가 매긴다(10/27 피드백 §11-3 — 담당자 직접 입력 폐지).
     *
     * <p>★<b>DSRE와 같은 규칙(순수 숫자 순번)</b>에 대역만 띄운다 —
     * {@link SequenceService#MATERIAL_CODE_BASE} + 순번이라 첫 자재가 {@code 100001}이다.
     * 왜 이 규칙인지는 {@link SequenceService#SEQ_MATERIAL} 주석과 {@code V102} 참고.
     *
     * <p>생성값이라 중복은 원칙적으로 생기지 않지만, 과거 수기 등록분이 우연히 10만 대역
     * 숫자일 수 있어 그때만 다음 번호로 넘어간다(채번은 단조증가라 몇 칸이면 벗어난다).
     */
    private String nextCode() {
        for (int i = 0; i < CODE_RETRY_LIMIT; i++) {
            String code = String.valueOf(
                    SequenceService.MATERIAL_CODE_BASE + sequenceService.next(SequenceService.SEQ_MATERIAL));
            if (!materialRepository.existsByCode(code)) {
                return code;
            }
        }
        throw new BusinessException(ErrorCode.INTERNAL_ERROR,
                "자재코드를 매기지 못했습니다 — 이미 쓰이는 코드가 연속 " + CODE_RETRY_LIMIT + "건입니다");
    }

    @Transactional
    public MaterialResponse update(Long id, MaterialRequest req) {
        Material m = getOrThrow(id);
        m.update(req.name(), req.materialType(), req.useYn(), req.memo());
        m.changeCategory(req.catCode(), resolveCatName(req.catCode(), req.catName()));
        return MaterialResponse.from(m);
    }

    /**
     * 논리삭제. ★<b>BOM에 매칭돼 있으면 막는다</b> —
     * 지우면 그 세트의 소요수량이 조용히 사라져 물류 작업비가 줄어든다.
     * 쓰지 않으려면 {@code useYn=false}로 두면 목록에서만 빠지고 기존 매칭은 유지된다.
     */
    @Transactional
    public void delete(Long id, long matchedCount) {
        if (matchedCount > 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "세트 구성에 매칭된 자재는 삭제할 수 없습니다(" + matchedCount + "건). "
                            + "매칭을 먼저 해제하거나 사용여부를 N으로 두세요.");
        }
        getOrThrow(id).markDeleted(currentAuditor.username());
    }

    @Transactional(readOnly = true)
    public Material getOrThrow(Long id) {
        return materialRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "자재가 없습니다. id=" + id));
    }
}
