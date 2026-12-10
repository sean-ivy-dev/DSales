package com.daesung.sales.product.service;

import com.daesung.sales.common.audit.CurrentAuditor;
import com.daesung.sales.audit.entity.MasterEntityType;
import com.daesung.sales.audit.service.MasterChangeLogService;
import com.daesung.sales.common.code.MasterCodes;
import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import com.daesung.sales.common.response.PageResponse;
import com.daesung.sales.product.dto.BomRegisterRequest;
import com.daesung.sales.product.dto.BomResponse;
import com.daesung.sales.product.dto.ProductFlagBulkRequest;
import com.daesung.sales.product.dto.ProductFlagBulkResult;
import com.daesung.sales.product.dto.ProductCategoryRow;
import com.daesung.sales.product.dto.ProductCreateRequest;
import com.daesung.sales.product.dto.ProductResponse;
import com.daesung.sales.product.dto.ProductUpdateRequest;
import com.daesung.sales.product.entity.BomItem;
import com.daesung.sales.product.entity.Product;
import com.daesung.sales.product.entity.SalesDivision;
import com.daesung.sales.product.repository.BomItemRepository;
import com.daesung.sales.product.repository.ProductRepository;
import com.daesung.sales.product.repository.SalesDivisionRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService {

    private final ProductRepository productRepository;
    private final MasterChangeLogService masterChangeLogService;
    private final BomItemRepository bomItemRepository;
    private final CurrentAuditor currentAuditor;
    private final com.daesung.sales.material.repository.MaterialBomRepository materialBomRepository;
    private final com.daesung.sales.inventory.repository.InventoryRepository inventoryRepository;
    private final com.daesung.sales.inventory.repository.InventoryTxnRepository inventoryTxnRepository;
    private final SalesDivisionRepository salesDivisionRepository;
    private final SalesDivisionService salesDivisionService;

    /**
     * 도서 목록. 검색어 + <b>노출 플래그 2종</b>으로 좁힌다.
     *
     * <p>★수불부노출과 단가노출은 <b>다른 축</b>이다(발주처 2026-08-21 E-7로 분리).
     * 수불부엔 안 나와도 단가는 매기는 상품이 있어 한 값으로 묶을 수 없다.
     */
    public PageResponse<ProductResponse> findAll(String keyword, Boolean ledgerVisible,
                                                 Boolean priceVisible, Pageable pageable) {
        return findAll(keyword, ledgerVisible, priceVisible, null, false, pageable);
    }

    /** 위와 같되 {@code updatedSince} 이후 등록·수정된 것만(B-1). */
    public PageResponse<ProductResponse> findAll(String keyword, Boolean ledgerVisible,
                                                 Boolean priceVisible,
                                                 java.time.LocalDateTime updatedSince,
                                                 Pageable pageable) {
        return findAll(keyword, ledgerVisible, priceVisible, updatedSince, false, pageable);
    }

    /**
     * 위와 같되 사용여부 N(=삭제한 도서)을 포함할지 고를 수 있다.
     *
     * <p>근거: 발주처 검수 F-36. 기본은 <b>제외</b>다 — 삭제 API가 {@code use_yn=false}
     * 논리삭제인데 목록이 그걸 안 걸러서 "지웠는데 그대로 있다"로 보였다.
     */
    public PageResponse<ProductResponse> findAll(String keyword, Boolean ledgerVisible,
                                                 Boolean priceVisible,
                                                 java.time.LocalDateTime updatedSince,
                                                 boolean includeUnused,
                                                 Pageable pageable) {
        return findAll(keyword, ledgerVisible, priceVisible, updatedSince, includeUnused, null, pageable);
    }

    /**
     * 위와 같되 <b>사용여부를 직접 지정</b>한다({@code useYn=false} = 사용 중지만).
     *
     * <p>프론트 요청 2026-11-09 — 목록 조건이 "빼고 보기 / 함께 보기 / <b>사용 중지만</b>" 3가지다.
     * ‼️화면에서 걸러낼 수 없다(페이징이라 총 건수·페이지 수가 틀어진다).
     */
    public PageResponse<ProductResponse> findAll(String keyword, Boolean ledgerVisible,
                                                 Boolean priceVisible,
                                                 java.time.LocalDateTime updatedSince,
                                                 boolean includeUnused,
                                                 Boolean useYn,
                                                 Pageable pageable) {
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        Page<Product> page = productRepository.search(
                kw, ledgerVisible, priceVisible, includeUnused, useYn, updatedSince, pageable);
        // 세부구분 마스터는 몇 줄짜리라 한 번에 읽어 맵으로 쓴다 — 상품마다 조회하면 목록 한 장에 수백 번이 된다.
        Map<String, SalesDivision> divisions = divisionsByCode();
        return PageResponse.of(page.map(p -> ProductResponse.from(p, divisions.get(p.getSalesDivision()))));
    }

    /**
     * 쓰이고 있는 분류코드 목록(도서 등록 화면 선택용).
     * 마스터 테이블이 아니라 실제 사용 중인 값의 집계다 — {@link ProductCategoryRow} 참고.
     */
    @Transactional(readOnly = true)
    public List<ProductCategoryRow> usedCategories() {
        return productRepository.findUsedCategories().stream()
                .map(a -> new ProductCategoryRow(a.getCatCode(), a.getCatName(), a.getProductCount()))
                .toList();
    }

    public ProductResponse findById(Long id) {
        Product product = getOrThrow(id);
        return ProductResponse.from(product, findDivision(product.getSalesDivision()));
    }

    /** 세부구분 코드 → 마스터 전량. 고정 목록 수준의 크기라 통째로 읽는다. */
    private Map<String, SalesDivision> divisionsByCode() {
        Map<String, SalesDivision> map = new java.util.HashMap<>();
        for (SalesDivision d : salesDivisionRepository.findAll()) {
            map.put(d.getCode(), d);
        }
        return map;
    }

    /** 세부구분 단건. 미지정(null/공백)이면 null — 대분류가 '미분류'로 나간다. */
    private SalesDivision findDivision(String code) {
        return (code == null || code.isBlank())
                ? null : salesDivisionRepository.findByCode(code).orElse(null);
    }

    @Transactional
    public ProductResponse create(ProductCreateRequest req) {
        // ★값이 정해진 항목은 저장 직전에 좁힌다. 화면 셀렉트만 믿으면 API 직접 호출로 뚫린다.
        String grade = MasterCodes.grade(req.grade());
        // ★도서코드는 **분류 안에서만** 유일하다. 레거시 bookData 의 기본키가
        //   (catCode, bookCode) 복합키였고, 01·02·03 같은 짧은 코드를 분류마다 다시 쓴다.
        //   전역 유니크로 막고 있어 같은 코드를 다른 분류에 못 넣었다(2026-09-17 지적 B-11).
        //   우리 매출 업로드도 이미 (분류+도서) 조합으로 상품을 찾고 있어 저장 쪽만 어긋나 있었다.
        String catCode = (req.catCode() == null) ? "" : req.catCode();
        productRepository.findByCatCodeAndCode(catCode, req.code()).ifPresent(p -> {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "이미 존재하는 상품코드: " + req.code() + " (분류 " + catCode + ")");
        });
        // 세부구분은 이제 마스터 값이다. 예전처럼 자유 문자열로 두면 오타가 그대로 새 구분이 되어
        // 같은 뜻의 값이 여러 표기로 흩어지고, 대분류 매핑이 없어 집계에서 빠진다.
        salesDivisionService.validateCode(req.salesDivision());
        Product product = Product.create(
                req.code(), req.name(), req.contentType(), req.set(),
                req.price(), req.taxFree(), grade,
                req.catCode(), req.catName(), req.useYnOrDefault(),
                req.salesDivision(), req.ledgerVisibleOrDefault(), req.webVisibleOrDefault(),
                req.stockManagedOrDefault());
        product.applyExtra(req.productYear(), req.productType(), req.supplyRate());
        // 단가노출은 미지정 시 수불부노출을 따른다 — V60 분리 이전 데이터와 같은 모양이 되게.
        product.applyPriceVisible((req.priceVisible() != null)
                ? req.priceVisible() : req.ledgerVisibleOrDefault());
        // 지정 거래처 전용은 미지정이면 false — 기본은 '매핑대로'다(11/04 회신 §1).
        product.applyRestrictedVisible((req.restrictedVisible() != null) && req.restrictedVisible());
        Product saved = productRepository.save(product);
        return ProductResponse.from(saved, findDivision(saved.getSalesDivision()));
    }

    /** 도서 수정. 바뀐 필드는 변경이력에 남는다(발주처 확정 3-1 라). 스냅샷은 수정 전에 뜬다. */
    @Transactional
    public ProductResponse update(Long id, ProductUpdateRequest req) {
        Product product = getOrThrow(id);
        // 도서 수정은 부분 수정이라 서로 다른 칸을 고치면 덜 위험하지만,
        // 같은 칸을 동시에 고치면 여전히 나중 저장이 이긴다. 버전을 보내면 그걸 막는다.
        com.daesung.sales.common.idempotency.VersionGuard.check(
                req.version(), product.getVersion(), "도서");
        String grade = MasterCodes.grade(req.grade());
        // ★수정은 **부분 수정**이다(안 보낸 필드는 유지). 그래서 필수 애너테이션을 뗐는데,
        //   이름만은 빈 문자열을 막는다 — 이름 없는 상품은 목록·리포트에서 찾을 수 없다.
        //   null(안 보냄)과 ""(비우겠다)는 다른 의사표시라 여기서 갈라 준다.
        if (req.name() != null && req.name().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "상품명은 비울 수 없습니다.");
        }
        // ★수정에서 세부구분을 **비우는 것**만 막는다(프론트 G-3 "등록·수정 때 필수").
        //   ‼️null 은 막지 않는다 — 이 화면은 부분 수정이라 null = "안 보냈다 = 유지"다.
        //   필수로 쳐서 null 까지 막으면 정가만 고치려 보낸 요청이 거부된다.
        //   ""(비우겠다)와 null(안 보냄)은 다른 의사표시라 여기서 갈라 준다(상품명과 같은 규칙).
        if (req.salesDivision() != null && req.salesDivision().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "세부구분은 비울 수 없습니다 — 비우면 그 상품 매출이 미분류로 떨어집니다.");
        }
        salesDivisionService.validateCode(req.salesDivision());
        assertSetSwitchAllowed(product, req.set());
        Map<String, String> before = product.auditSnapshot();
        product.update(req.name(), req.contentType(), req.set(),
                req.price(), req.taxFree(), grade,
                req.catCode(), req.catName(), req.useYn(),
                req.salesDivision(), req.ledgerVisible(), req.webVisible(), req.stockManaged());
        product.applyExtra(req.productYear(), req.productType(), req.supplyRate());
        // 수정에서는 미지정이면 기존 값을 그대로 둔다(다른 필드와 같은 규칙).
        product.applyPriceVisible(req.priceVisible());
        product.applyRestrictedVisible(req.restrictedVisible());
        masterChangeLogService.recordDiff(MasterEntityType.PRODUCT, product.getId(), product.getCode(),
                before, product.auditSnapshot());
        return ProductResponse.from(product, findDivision(product.getSalesDivision()));
    }

    /**
     * ‼️<b>직접 붙인 자재가 있는 단품을 「세트」로 바꾸지 못하게 막는다</b>(PM 2026-12-08 · 12/1 0회차 사고).
     *
     * <p>출고 때 자재를 빼는 규칙은 <b>단품이면 직접 연결 자재를 빼고, 세트면 빼지 않는다</b>(세트는 조립 때
     * 이미 뺐다고 본다 — {@code InventoryService.applyRoundMaterials}). 그래서 자재를 직접 붙인 단품을
     * 세트로 바꾸면 그 뒤 출고가 <b>소리 없이 자재를 안 뺀다</b>.
     * 운영 D.CODE 0회차 두 권이 11/28 22:20 세트로 바뀐 채 12/1 교사용 40부가 나갔고 자재가 그대로였다
     * (변경 이력 master_change_log 로 확인).
     *
     * <p>★<b>「구성 상품이 없으면 세트 불가」로 넓게 막지 않는다.</b> 운영 세트 28개 중 24개가
     * 구성 상품 없이 먼저 등록돼 있다(2027 SET — 회차는 나중에 붙인다). 넓게 막으면 그 24개는
     * 값 하나 고치려 해도 저장이 거부된다. 사고가 난 모양 — <b>구성 상품 0 + 직접 연결 자재 있음</b> — 만 막는다.
     */
    private void assertSetSwitchAllowed(Product product, Boolean set) {
        if (!Boolean.TRUE.equals(set) || product.isSet()) {
            return;   // 세트로 「바꾸는」 저장만 본다(이미 세트인 것은 그대로 둔다)
        }
        boolean hasComponents = !bomItemRepository.findByParentId(product.getId()).isEmpty();
        long direct = materialBomRepository.findBySet(product.getId()).stream()
                .filter(b -> b.getRoundProduct() == null).count();
        if (!hasComponents && direct > 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "구성 상품이 없는 도서는 세트로 저장할 수 없습니다 — 이 도서에 직접 붙인 자재가 "
                            + direct + "건 있어, 세트로 두면 출고 때 자재가 빠지지 않습니다. "
                            + "(" + product.getCode() + " " + product.getName() + ") "
                            + "회차 구성을 먼저 넣거나 단품으로 두세요.");
        }
    }

    @Transactional
    public void deactivate(Long id) {
        getOrThrow(id).deactivate();
    }

    /**
     * <b>완전 삭제</b>(F-36) — 참조가 <b>하나도 없을 때만</b> 행을 지운다.
     *
     * <p>발주처 요청: "(우클릭) **삭제** 기능. 지금은 사용 중지만 있음".
     * 레거시는 실제로 물리삭제다(`도서관리.vb:467` — 그리드 행 제거 후 {@code DataAdapter.Update}).
     *
     * <p>‼️<b>레거시를 그대로 따라 할 수 없다.</b> 레거시는 FK 가 없었고 우리는 매출·재고가
     * 이 상품을 가리킨다. 지우면 과거 매출의 상품이 사라져 수불부·리포트가 통째로 깨진다.
     * 그래서 <b>참조를 먼저 세고</b>, 하나라도 있으면 무엇이 몇 건인지 알려주며 거부한다.
     *
     * <p>★거부가 곧 안내다 — "지울 수 없습니다"만 띄우면 담당자는 왜인지 모른 채
     * 사용 중지로 돌아간다. 걸린 곳과 건수를 주면 스스로 판단할 수 있다.
     *
     * <p>잘못 만든 도서를 바로 지우는 것이 이 기능의 쓰임이다 — 그런 도서는 참조가 없다.
     */
    @Transactional
    public void deleteHard(Long id) {
        Product product = getOrThrow(id);
        String refs = referenceSummary(id);
        if (refs != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "참조가 있어 완전 삭제할 수 없습니다 — " + refs
                            + ". 더 쓰지 않을 도서는 '사용 중지'로 두면 목록에서만 빠지고"
                            + " 과거 기록은 그대로 남습니다.");
        }
        // ‼️**이미 지워진(논리삭제) 행을 먼저 물리삭제한다.** 위 검사는 그 행을 빼고 세므로
        //   여기서 치우지 않으면 FK 가 가리키는 도서가 없어져 **500** 이 난다(PM 승인 2026-11-26).
        //   논리삭제를 쓰는 곳은 넷이다 — 매출 · 재고이벤트 · 세트구성 · 물류단가.
        //   ★살아 있는 행은 위 검사가 막으므로, 여기 오는 것은 전부 "이미 지운 것"뿐이다.
        productRepository.hardDeleteSoftDeletedTxns(id);
        productRepository.hardDeleteSoftDeletedSales(id);
        // ★그리고 **이 도서에 딸린 설정·캐시**도 함께 치운다(PM 승인 2026-11-26) —
        //   세트 구성 · 자재 매칭 · 물류단가 · 잔량 0 재고. 도서가 없으면 쓸 데가 없다.
        //   ‼️**남의 세트 구성품**과 **잔량이 0이 아닌 재고**는 위 검사가 막는다.
        //     조용히 지우면 남의 세트가 깨지고, 있는 물건이 장부에서 사라진다.
        productRepository.hardDeleteOwnBom(id);
        productRepository.hardDeleteMaterialBom(id);
        productRepository.hardDeleteRates(id);
        productRepository.hardDeleteEmptyInventory(id);
        Product target = getOrThrow(id);   // 벌크 DELETE 가 컨텍스트를 clear 한다
        productRepository.delete(target);
    }

    /**
     * 이 도서를 <b>참조하는 곳</b>과 건수 — <b>지우지 않고</b> 본다.
     *
     * <p>★완전 삭제 전에 "무엇이 몇 건 걸려 있나"를 알려면 전엔 <b>삭제를 호출해 보는 수밖에</b>
     * 없었다. 참조가 없는 도서였다면 그 호출로 <b>정말 지워진다</b> —
     * "대상 목록을 먼저 보내 달라"(PM 2026-11-26)는 요구를 안전하게 맞출 수 없었다.
     *
     * @return 참조처 이름 → 건수. 0건인 곳은 빠진다
     */
    public java.util.Map<String, Long> references(Long id) {
        getOrThrow(id);
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        for (Object[] r : productRepository.countReferences(id)) {
            long cnt = ((Number) r[1]).longValue();
            if (cnt > 0) {
                out.put((String) r[0], cnt);
            }
        }
        return out;
    }

    /** 참조 요약 문자열. 없으면 null. */
    private String referenceSummary(Long id) {
        StringBuilder sb = new StringBuilder();
        for (Object[] r : productRepository.countReferences(id)) {
            long cnt = ((Number) r[1]).longValue();
            if (cnt > 0) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(r[0]).append(' ').append(cnt).append("건");
            }
        }
        return (sb.length() == 0) ? null : sb.toString();
    }

    /**
     * BOM 구성 등록(기존 구성 대체). 완제품은 세트(is_set)로 표시.
     *
     * <p>기존 구성은 물리삭제가 아니라 논리삭제로 대체된다(게이트규칙) — 언제 어떤 구성이었는지가
     * 남아야 과거 조립/해체 수량을 소명할 수 있다.
     */
    @Transactional
    public BomResponse registerBom(Long parentId, BomRegisterRequest req) {
        getOrThrow(parentId);   // 존재 검증(삭제 전)
        bomItemRepository.softDeleteByParentId(parentId, LocalDateTime.now(), currentAuditor.username());
        Product parent = getOrThrow(parentId);   // 벌크 UPDATE가 컨텍스트를 clear하므로 재로딩
        List<BomItem> saved = new ArrayList<>();
        for (BomRegisterRequest.Component c : req.components()) {
            if (c.childProductId().equals(parentId)) {
                throw new BusinessException(ErrorCode.INVALID_INPUT, "구성품이 완제품과 같을 수 없습니다.");
            }
            Product child = productRepository.findById(c.childProductId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                            "구성품 상품이 없습니다. id=" + c.childProductId()));
            saved.add(bomItemRepository.save(BomItem.create(parent, child, c.ratio())
                    .applyDetail(c.round(), c.examDate(), c.separatePack(), c.materialType())));
        }
        parent.markAsSet();
        return BomResponse.from(parent, saved);
    }

    /**
     * 세트 <b>구성 비우기</b> — 구성품을 다 지우고 세트 표시도 내린다.
     *
     * <p>‼️{@code PUT /{id}/bom} 은 {@code @NotEmpty} 라 <b>빈 목록으로 비울 수 없었다</b>.
     * 그래서 한 번 세트가 된 도서는 구성을 풀 길이 없고, 참조가 남아 <b>도서를 지울 수도 없었다</b>
     * (발주처 2026-11-26 — 테스트로 등록한 2027 도서 3건을 지우려는데 세트 구성 4행이 걸렸다).
     *
     * <p>★{@code PUT} 에서 빈 목록을 허용하는 쪽은 택하지 않았다 — 실수로 빈 본문을 보내면
     * 멀쩡한 세트가 조용히 풀린다. <b>비우는 것은 따로 부르게</b> 한다.
     *
     * @return 비운 뒤 상태(구성 0건)
     */
    @Transactional
    public BomResponse clearBom(Long parentId) {
        Product target = getOrThrow(parentId);

        // ‼️**재고가 남아 있으면 막는다**(발주처 확정 2026-11-28).
        //   구성이 없으면 조립·해체가 아예 돌지 않는다(InventoryService: "BOM 구성이 없습니다").
        //   그래서 조립해 둔 세트의 구성을 지우면 **그 재고를 되돌릴 길이 사라진다.**
        //
        //   ★「조립으로 생긴 재고」만 가려내지 않고 **그 세트의 현재 재고 전부**를 본다 —
        //     재고는 들어온 경로를 구분해 쌓이지 않는다(입고분과 조립분이 한 칸에 섞인다).
        //     어느 쪽이든 재고가 남아 있으면 해체할 일이 생길 수 있다.
        //
        //   ★창고를 가리지 않는다(`sumQtyByProductId`). 한 창고가 0이어도 다른 창고에 남아 있으면
        //     푸는 순간 그 재고가 묶인다.
        //
        //   ‼️막을 때 **남은 수량을 문구에 담는다**(PM 요청) — 「왜 안 되는지」를 화면에서
        //     바로 알 수 있어야 담당자가 다음 행동(해체 / 소진)을 고른다.
        //
        //   ‼️**조립·해체 이력이 없으면 막지 않는다**(PM 확정 12/7 회신08 — 12/11 이후 묶음).
        //     12/7 D.CODE 0회차: 세트 재고 -20 은 **교사용 출고 음수**였지 조립 재고가 아니었는데
        //     이 가드에 막혀 구성을 못 풀었다. 「되돌릴 길」이 필요한 건 조립으로 생긴 재고뿐이다.
        int remain = inventoryRepository.sumQtyByProductId(parentId);
        if (remain != 0 && inventoryTxnRepository.hasAssemblyHistory(parentId)) {
            throw new BusinessException(ErrorCode.BOM_STOCK_REMAINS,
                    "세트 재고 " + remain + "부가 남아 있어 구성을 풀 수 없습니다. "
                            + "(" + target.getCode() + " " + target.getName() + ") "
                            + "먼저 해체하거나 재고를 모두 소진한 뒤 다시 시도하세요.");
        }

        // ‼️**자재가 연결돼 있으면 막는다**(발주처 2026-12-01 3-(2)).
        //   구성을 풀면 그 세트는 단품이 되는데, **회차에 걸린 자재와 공통 자재**가 그대로 남아
        //   어느 상품에도 매달리지 않은 연결이 된다. 그 상태로는 자재 수불부·작업비가
        //   무엇을 보고 세는지 알 수 없다.
        //
        //   (처음엔 발주처 2026-12-01 3-(2) "공통 자재 포함"으로 공통도 막았다 — 아래에서 바뀜)
        //   ★재고 가드와 **따로** 둔다 — 사유가 다르면 문구도 달라야 한다.
        //
        //   ‼️**회차 전용 자재만 막는다 · 공통 자재는 막지 않는다**(PM 확정 12/7 회신08).
        //     공통 자재(회차 지정 없음)는 구성을 풀면 **단품 직접 연결**이 된다 — 단품 출고 때
        //     그 자재가 빠지는 원래 규칙 그대로다(12/7 D.CODE 0회차가 원래 그 상태였다).
        //     회차 전용 자재는 회차 상품(구성 줄)이 사라지면 매달릴 곳이 없어 그대로 막는다.
        java.util.List<com.daesung.sales.material.entity.MaterialBom> materialLinks =
                materialBomRepository.findBySet(parentId).stream()
                        .filter(b -> b.getRoundProduct() != null).toList();
        if (!materialLinks.isEmpty()) {
            throw new BusinessException(ErrorCode.BOM_MATERIAL_LINKED,
                    "회차 자재 " + materialLinks.size() + "건이 연결돼 있어 구성을 풀 수 없습니다. "
                            + "(" + target.getCode() + " " + target.getName() + ") "
                            + "[도서관리 > 자재 연결]에서 자재를 먼저 푼 뒤 다시 시도하세요.");
        }

        bomItemRepository.softDeleteByParentId(parentId, LocalDateTime.now(), currentAuditor.username());
        Product parent = getOrThrow(parentId);   // 벌크 UPDATE 가 컨텍스트를 clear 한다
        parent.markAsSingle();
        return BomResponse.from(parent, List.of());
    }

    public BomResponse getBom(Long parentId) {
        Product parent = getOrThrow(parentId);
        return BomResponse.from(parent, bomItemRepository.findByParentId(parentId));
    }

    // ── 거래처별 단가는 축이 바뀌어 이 클래스에서 빠졌다 ─────────────────────
    //   34p는 도서 × 거래처가 아니라 **거래처 × 대분류**다(정본 34p, V42).
    //   담당 클래스: PartnerSupplyRateService.

    /**
     * 도서 Y/N 항목 일괄 변경. 근거: 발주처 요청(1-3) "각 열을 일괄로 처리(전체선택 등)".
     *
     * <p>지정하지 않은 플래그는 건드리지 않는다. 그리고 <b>변경이력을 건별로 남긴다</b> —
     * 한 번에 수백 건을 바꾸는 동작이라, 잘못 눌렀을 때 무엇이 바뀌었는지 되짚을 수 없으면
     * 원상복구가 불가능하다(발주처가 변경이력을 요청한 이유가 바로 이런 경우다).
     */
    @Transactional
    public ProductFlagBulkResult bulkUpdateFlags(ProductFlagBulkRequest req) {
        if (req.hasNoFlag()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "변경할 항목을 하나 이상 지정해야 합니다(Web게시·면세·수불부노출·사용여부·재고관리·특약점재고현황교재).");
        }
        int changed = 0;
        int unchanged = 0;
        List<Long> notFound = new ArrayList<>();

        // ★분류코드를 주면 그 분류 전체가 대상이다(발주처 2026-08-31: 수불부/단가 노출은
        //   분류명(콘텐츠) 단위로 설정). 저장은 도서 단위 그대로라 단일 소스가 유지된다 —
        //   분류별 설정을 따로 저장하면 도서 값과 어긋났을 때 어느 쪽이 이기는지가 또 규칙이 된다.
        List<Long> targets = (req.catCode() != null && !req.catCode().isBlank())
                ? productRepository.findIdsByCatCode(req.catCode().trim())
                : (req.productIds() == null ? List.of() : req.productIds());
        if (targets.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "대상이 없습니다. 도서 id 목록이나 분류코드를 지정하세요.");
        }

        for (Long id : targets.stream().distinct().toList()) {
            var found = productRepository.findById(id);
            if (found.isEmpty()) {
                notFound.add(id);
                continue;
            }
            Product p = found.get();
            Map<String, String> before = p.auditSnapshot();
            p.updateFlags(req.webVisible(), req.taxFree(), req.ledgerVisible(),
                    req.useYn(), req.stockManaged(), req.priceVisible(), req.restrictedVisible(),
                    req.dealerStockListed());
            Map<String, String> after = p.auditSnapshot();
            if (before.equals(after)) {
                unchanged++;
                continue;
            }
            masterChangeLogService.recordDiff(MasterEntityType.PRODUCT, p.getId(), p.getCode(),
                    before, after);
            changed++;
        }
        return new ProductFlagBulkResult(targets.size(), changed, unchanged, notFound);
    }

    /** 거래처별 단가 스냅샷(변경이력용). */
    private Product getOrThrow(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "상품이 없습니다. id=" + id));
    }
}
