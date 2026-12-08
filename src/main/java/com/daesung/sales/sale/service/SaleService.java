package com.daesung.sales.sale.service;

import com.daesung.sales.audit.entity.StatusEntityType;
import com.daesung.sales.consignment.dto.ConsignmentOutRequest;
import com.daesung.sales.consignment.dto.ConsignmentOutResponse;
import com.daesung.sales.consignment.service.ConsignmentService;
import com.daesung.sales.audit.service.StatusHistoryService;
import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import com.daesung.sales.common.money.Amounts;
import com.daesung.sales.common.query.MultiSelect;
import com.daesung.sales.closing.service.PeriodLockService;
import com.daesung.sales.common.response.PageResponse;
import com.daesung.sales.common.sequence.SequenceService;
import com.daesung.sales.inventory.entity.TxnType;
import com.daesung.sales.inventory.service.InventoryService;
import com.daesung.sales.partner.entity.Partner;
import com.daesung.sales.partner.repository.PartnerRepository;
import com.daesung.sales.product.entity.Product;
import com.daesung.sales.product.entity.SalesDivision;
import com.daesung.sales.product.repository.ProductRepository;
import com.daesung.sales.product.repository.SalesDivisionRepository;
import com.daesung.sales.sale.dto.ReturnInboundRequest;
import com.daesung.sales.sale.dto.ReturnableAgg;
import com.daesung.sales.sale.dto.ReturnableResponse;
import com.daesung.sales.sale.dto.SaleResponse;
import com.daesung.sales.sale.dto.SaleUpdateRequest;
import com.daesung.sales.sale.dto.GroupTotalResponse;
import com.daesung.sales.sale.dto.SalesEntryRequest;
import com.daesung.sales.sale.dto.SalesEntryResponse;
import com.daesung.sales.sale.entity.OrderChannel;
import com.daesung.sales.sale.entity.Sale;
import com.daesung.sales.sale.entity.SalesType;
import com.daesung.sales.sale.repository.SaleRepository;
import com.daesung.sales.salestype.entity.SalesCategory;
import com.daesung.sales.salestype.entity.ShipmentType;
import com.daesung.sales.salestype.entity.TradeClass;
import com.daesung.sales.salestype.service.OutTypeLookupService;
import com.daesung.sales.warehouse.entity.Warehouse;
import com.daesung.sales.warehouse.repository.WarehouseRepository;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class SaleService {

    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;

    private final SaleRepository saleRepository;
    private final EntryNumberService entryNumberService;
    private final PartnerRepository partnerRepository;
    private final ProductRepository productRepository;
    private final com.daesung.sales.product.service.PartnerSupplyRateService partnerSupplyRateService;
    private final SalesDivisionRepository salesDivisionRepository;
    private final com.daesung.sales.product.service.SalesDivisionService salesDivisionService;
    private final OutTypeLookupService outTypeLookupService;
    private final WarehouseRepository warehouseRepository;
    private final InventoryService inventoryService;
    private final com.daesung.sales.inventory.service.StockWarningCollector stockWarningCollector;
    private final PeriodLockService periodLockService;
    private final StatusHistoryService statusHistoryService;
    private final com.daesung.sales.common.audit.CurrentAuditor currentAuditor;
    private final SequenceService sequenceService;
    /** 위탁출고 진입점 재사용(명세 §4-1 · 프론트 C-1). 미결 원장·자동이고는 그쪽 로직 그대로. */
    private final ConsignmentService consignmentService;
    private final com.daesung.sales.consignment.repository.ConsignmentReturnRepository
            consignmentReturnRepository;
    private final com.daesung.sales.logistics.service.ShipmentService shipmentService;
    private final com.daesung.sales.school.repository.SchoolRepository schoolRepository;

    /**
     * 수기 매출 등록(일반 매출) + 재고 반영을 한 트랜잭션으로. 품목마다 금액 산출 → 매출번호(I) 채번 →
     * 매출 원장 기록 + 물류창고 재고 반영(정상출고=−차감/음수재고 방지, 반품=+복구). 위탁출고는 이 API 불가.
     * 반품(RETURN) 라인은 반품입고(29p)와 동일한 교재식 범위검증을 거친다(진입점 무관 동일 규칙).
     */
    @Transactional
    public SalesEntryResponse createEntries(SalesEntryRequest req) {
        return createEntries(req, null, null);
    }

    /**
     * 위탁출고 주문 수정 = <b>지우고 다시 등록</b>(한 트랜잭션, PM 2026-12-07).
     *
     * <p>제자리에서 수량을 고치지 않는 이유: 위탁출고는 이고·미결·발송 셋이 함께 서 있어
     * 하나만 고치면 장부가 갈린다. 삭제 규칙(발송 전·정산/반품 이력 없음)은
     * {@code ConsignmentService.deleteConsignOrder} 한 곳에 있다.
     *
     * <p>‼️<b>품목이 전부 위탁출고여야 한다</b> — 위탁을 일반 매출로 바꾸는 길로 쓰이면
     * 미결 없이 매출이 서 버린다. 그건 삭제 후 매출등록으로 하게 한다.
     */
    @Transactional
    public SalesEntryResponse reviseConsignOrder(String orderNo, String reason, SalesEntryRequest req) {
        if (req.items() == null || req.items().isEmpty()
                || !req.items().stream().allMatch(i -> i.shipmentType() == ShipmentType.CONSIGN_SHIP)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁출고 수정은 품목이 전부 위탁출고(CONSIGN_SHIP)여야 합니다 —"
                            + " 일반 매출로 바꾸려면 위탁출고를 지운 뒤 매출등록으로 넣으세요.");
        }
        var deleted = consignmentService.deleteConsignOrder(orderNo, reason);
        SalesEntryResponse created = createEntries(req);
        if (deleted.notice() == null) {
            return created;
        }
        // ★상품준비중이었으면 그 단계를 잇고, 물류에 다시 알리라는 안내를 붙인다(PM 2026-12-07).
        consignmentService.carryIntakeState(
                created.items().stream().map(SalesEntryResponse.Line::salesNo).toList(),
                com.daesung.sales.dsre.gateway.OrderState.valueOf(deleted.previousState()));
        List<SalesEntryResponse.Warning> warnings = new ArrayList<>(
                created.warnings() == null ? List.of() : created.warnings());
        warnings.add(new SalesEntryResponse.Warning("REPRINT_WORK_ORDER", null, null, 0, 0, 0, deleted.notice()));
        return new SalesEntryResponse(created.partnerId(), created.partnerName(), created.entryNo(),
                created.tradeSeq(), created.items(), warnings);
    }

    /**
     * 등록 본문. {@code fixedEntryNo}·{@code fixedTradeSeq} 가 주어지면 <b>그 번호를 그대로</b>
     * 쓴다 — 주문 통째 수정({@link #replaceEntry})이 쓰는 길이다.
     *
     * <p>★수정이 이 메서드를 **그대로 재사용**하는 이유: 등록과 수정이 각자 저장 로직을 가지면
     * 둘이 조금씩 어긋난다(재고 반영·거래처별 단가·경고 판정이 전부 여기 있다).
     * 번호만 고정하고 나머지는 등록과 한 글자도 다르지 않게 간다.
     */
    @Transactional
    public SalesEntryResponse createEntries(SalesEntryRequest req,
                                            String fixedEntryNo, Integer fixedTradeSeq) {
        return createEntries(req, fixedEntryNo, fixedTradeSeq, null);
    }

    /**
     * @param fallbackChannel 요청에 접수경로가 없을 때 쓸 값. <b>주문 수정이 원래 값을 넘긴다</b> —
     *                        매출등록 화면은 이 칸을 보내지 않으므로, 폴백이 없으면
     *                        <b>특약점 주문을 한 번 고치는 순간 '수기'로 바뀐다</b>
     *                        (PM 전달 2026-11-16 §3 지적). 등록 경로는 {@code null} 로 둔다.
     */
    @Transactional
    public SalesEntryResponse createEntries(SalesEntryRequest req,
                                            String fixedEntryNo, Integer fixedTradeSeq,
                                            com.daesung.sales.sale.entity.OrderChannel fallbackChannel) {
        // ★등록이라 **입력 하한까지** 본다(「매출 마무리」 §2-3 ㄱ) — 이관이 담당하는
        //   기간으로 손입력이 들어가면 12/10 이관이 같은 거래를 두 번 남긴다.
        //
        // ‼️<b>묶음 수정(replaceEntry)은 빼 준다</b>(프론트 지적 2026-11-18 §3).
        //   수정은 「지우고 다시 만들기」로 구현돼 있어 여기를 다시 지나는데,
        //   그러면 <b>날짜를 그대로 둔 수정</b>(수량·금액만 고치는 경우, 특약점 주문 수정)까지
        //   막혀 11월 말 주문을 12월 초에 고칠 길이 없어진다.
        //   하한 판단은 {@code replaceEntry} 가 <b>날짜가 바뀌었을 때만</b> 이미 했다.
        //   {@code fixedEntryNo} 가 있는 호출은 그 경로 하나뿐이다(호출부 실측).
        //   ★월마감은 여기서도 본다 — 그건 "그 달 숫자를 건드리지 말라"는 별개 규칙이다.
        if (fixedEntryNo == null) {
            periodLockService.assertEntryDateAllowed(req.salesDate());
        } else {
            periodLockService.assertNotLocked(req.salesDate());
        }

        // ★위탁출고는 **여기서 받아** 위탁 경로로 넘긴다(10/27 명세 §4-1 "주문 등록의
        //   출고유형에 '위탁출고'를 포함", 프론트 C-1). 예전엔 전용 화면(/consignment/out)만
        //   있었고 이 경로는 "위탁정산으로 처리하세요"로 막았다.
        //   ‼️미결 원장·자동이고·동시성 락은 그대로 위탁 쪽 로직을 쓴다 — 여기서 다시 짜면
        //     이중 장부가 둘로 갈린다. **진입점만** 넓히는 것이다.
        if (hasConsignShip(req)) {
            return consignEntries(req);
        }
        Partner partner = partnerRepository.findById(req.partnerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "거래처가 없습니다. id=" + req.partnerId()));
        // ★창고는 선택이다 — '미출고 매출'(문항사용료·학원매출 등)은 실물이 안 나간다.
        //   재고를 건드리지 않고 매출만 세우며, 거래명세서·물류 작업으로도 안 넘어간다.
        Warehouse warehouse = (req.warehouseId() == null) ? null
                : warehouseRepository.findById(req.warehouseId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                                "물류창고가 없습니다. id=" + req.warehouseId()));

        // 1단계: 라인 해석(상품·회계구분·정가·공급률 자동적용). 저장 전에 전 라인을 확정해야
        //        반품 범위검증을 요청 단위로(순서 무관) 판정할 수 있다.
        List<ResolvedItem> resolved = new ArrayList<>(req.items().size());
        for (SalesEntryRequest.Item item : req.items()) {
            resolved.add(resolve(item, partner));
        }
        // ★특강 여부 캐시(10/27 피드백 §3-4·4-12) — 세부구분 코드마다 한 번만 조회한다.
        //   같은 코드가 요청 안에 여러 번 나올 수 있어 매 아이템 조회는 불필요한 N+1이다.
        Map<String, Boolean> specialLectureCache = new HashMap<>();
        assertWarehouseWhenStockMoves(req, warehouse);
        List<SalesEntryResponse.Warning> warnings = collectReturnWarnings(partner.getId(), resolved);
        // ★「매출 반품」(창고 없는 반품)은 **경고로 알린다** — 저장은 된다.
        //   재고가 돌아오지 않는 것이 이 구분의 뜻이지만, 출고 반품을 넣으려다 창고를
        //   안 고른 실수도 같은 모양이다. 조용히 통과시키면 담당자는 물건이 장부에
        //   안 돌아온 줄 모른다(초과 반품을 경고로 알리는 것과 같은 결).
        if (warehouse == null) {
            for (ResolvedItem r : resolved) {
                if (r.salesCategory() != SalesCategory.RETURN || r.item().qty() == 0) {
                    continue;
                }
                warnings.add(new SalesEntryResponse.Warning(
                        "RETURN_WITHOUT_WAREHOUSE", r.product().getId(), r.product().getCode(),
                        0L, r.item().qty(), 0L,
                        "출고 창고를 고르지 않은 반품입니다(매출 반품). 매출만 음수로 서고"
                                + " 재고는 돌아오지 않으며 출고/반품 조회에도 나오지 않습니다."
                                + " 실물이 돌아온 반품이면 출고 창고를 골라 주세요."));
            }
        }

        // 2단계: 저장 + 재고 반영.
        String datePart = req.salesDate().format(YYYYMMDD);
        // ★등록 묶음번호(현장 피드백 2026-10-14 B-4) — "여러 매출을 등록했을 때 등록 순서로 순번".
        //   매출번호(I-)는 줄마다 채번돼 "한 번에 올린 것"을 가리키지 못한다.
        //   묶음번호 하나를 먼저 뽑고, 줄마다 1,2,3… 을 붙인다.
        String entryNo = (fixedEntryNo != null) ? fixedEntryNo
                : entryNumberService.next(req.salesDate());
        int entrySeq = 0;
        // ★거래순번은 **등록 한 번에 한 번만** 뽑는다(10/27 명세 §3-6 "하루에 5번 주문하면 1~5").
        //   예전엔 발송(작업요청서)이 생길 때마다 뽑아, 같은 날 같은 학교면 발송이 한 건에
        //   합쳐지면서 순번도 1개뿐이었다(프론트 B-2② 지적). 여기서 한 번 정해
        //   이 묶음의 모든 줄과 그 줄이 만든 발송이 **같은 번호**를 쓴다.
        int tradeSeq = (fixedTradeSeq != null) ? fixedTradeSeq
                : shipmentService.nextTradeSeq(req.partnerId(), req.salesDate());
        List<SalesEntryResponse.Line> lines = new ArrayList<>();

        for (ResolvedItem r : resolved) {
            SalesEntryRequest.Item item = r.item();
            Product product = r.product();

            Amounts amt = Amounts.of(r.unitPrice(), r.supplyRate(), item.qty(), product.isTaxFree(),
                    item.tax(), r.discountAmount());
            long supplyAmount = amt.supplyAmount();
            long tax = amt.tax();
            long totalAmount = amt.totalAmount();

            String salesNo = "I-" + datePart + "-" + sequenceService.next(SequenceService.SEQ_INVOICE);

            Sale sale = Sale.create(salesNo, req.salesDate(), partner, product,
                    SalesType.NORMAL_SALES, item.shipmentType(), r.salesCategory(),
                    r.unitPrice(), r.supplyRate(), item.qty(),
                    supplyAmount, tax, totalAmount, item.procType(), item.memo());
            // ★공급가액을 직접 입력했으면 계산값을 덮는다(현장 피드백 2026-10-14 B-3).
            //   정가·공급률은 입력한 그대로 둔다 — 금액에 맞춰 역산하면 담당자가 적어 둔 조건이 사라진다.
            if (item.supplyAmount() != null) {
                sale.overrideSupplyAmount(item.supplyAmount());
                supplyAmount = item.supplyAmount();
                totalAmount = supplyAmount + tax;
            }
            sale.applyDiscount(r.discountAmount());   // 적용된 할인액을 남긴다(매핑은 나중에 바뀐다)
            sale.applyWarehouse(warehouse);   // 출고 창고(7p 재고위치 · 27p 출고창고)
            // 접수경로(I-2). 요청에 없으면 폴백(주문 수정은 원래 값) — 둘 다 없으면 null 로
            // 두고 조회에서 '수기'로 해석한다.
            sale.applyChannel((req.channel() != null) ? req.channel() : fallbackChannel);
            sale.applyUploadDetail(item.schoolCode(), item.schoolName(), item.round());   // 학교·회차(12p)
            sale.applyPackType(item.packType());   // 포장구분(회차별 작업현황 집계축)
            sale.applyEntry(entryNo, ++entrySeq);  // 등록 묶음·순번(B-4)
            sale.applyTradeSeq(tradeSeq);          // 거래순번(주문 단위, §3-6)
            // ★체크 상태를 **저장**한다(프론트 B-4④). 예전엔 작업요청서를 만들지 말지
            //   판단하는 데만 쓰고 버려서, 주문을 불러와 고칠 때 되살릴 수 없었다.
            sale.applyOnlySales(Boolean.TRUE.equals(req.onlySales()));
            saleRepository.save(sale);

            // 재고 반영(한 트랜잭션): 출고유형 → 부호/이벤트유형. 위탁·취소는 이 API 불가.
            // 재고 미관리 상품(모의고사 등 인원기반)은 차감·이벤트 없음. shipmentType 유효성은 항상 검사.
            // ★★수량 0 — 등록은 허용하되 **재고도 작업지시도 만들지 않는다**(F-17).
            //   발주처 원문: "매출만 있는 상품은 수량 없이 금액만 등록함.
            //   수량 1 이상은 **알림만 띄우고 등록은 허용**(레거시는 수량 0 + 금액 등록 가능)".
            //   ‼️뺄 물건이 없는데 재고 이벤트를 남기면 수불부에 0짜리 줄이 쌓이고,
            //     0부를 보내라는 작업지시가 물류로 가면 담당자가 헛걸음한다.
            if (item.qty() == 0) {
                stockWarningCollector.add(com.daesung.sales.inventory.dto.StockWarning.zeroQty(
                        product.getId(), product.getCode()));
            }
            int delta = stockDelta(item.shipmentType(), item.qty());
            int stockBalance = 0;
            if (warehouse != null && product.isStockManaged() && item.qty() != 0) {
                TxnType txnType = (delta >= 0) ? TxnType.RETURN : TxnType.OUTBOUND;
                stockBalance = inventoryService.applyShipment(product, warehouse, delta, txnType,
                        item.shipmentType(), req.salesDate(), salesNo, item.memo());
            }

            // 물류 작업 단위(발송 건) 확보 — 레거시도 매출등록 시점에 sendData를 만든다(UC_TabPages.vb:752).
            // 반품은 들어오는 물건이라 내보낼 작업이 없다.
            // ★미출고 매출(창고 없음)도 만들지 않는다 — 내보낼 물건이 없는데 작업지시가 서면
            //   물류 대기목록에 영원히 안 끝나는 건이 쌓인다(정본 13p "거래명세서·물류 연계 제외").
            // ★「매출만(배송X)」이면 작업지시를 만들지 않는다 — 레거시 CheckBox_OnlySales 가
            //   하던 일이 정확히 이것이다(UC_TabPages.vb:749, sendData INSERT 건너뜀).
            //   재고는 평소대로 빠진다 — 창고를 비우는 것과는 다른 축이다.
            // ★특강도 작업지시를 만들지 않는다(10/27 피드백 §3-4·4-12) — 레거시에서 특강은
            //   작업요청서·출고/반품 조회에 안 나오고 통합 매출 조회에만 기록된다.
            //   재고는 매출만(배송X)과 같은 축으로, 평소대로 빠진다.
            boolean isSpecialLecture = specialLectureCache.computeIfAbsent(product.getSalesDivision(),
                    code -> (code != null)
                            && salesDivisionRepository.findByCode(code)
                                    .map(d -> d.getMajorCategory() == com.daesung.sales.product.entity.MajorCategory.SPECIAL_LECTURE)
                                    .orElse(false));
            // ★수량 0 도 작업지시를 만들지 않는다(F-17) — 내보낼 물건이 없는데 지시가 서면
            //   물류 대기목록에 영원히 안 끝나는 건이 쌓인다(미출고 매출과 같은 이유).
            if (r.salesCategory() != SalesCategory.RETURN && warehouse != null
                    && !Boolean.TRUE.equals(req.onlySales()) && !isSpecialLecture
                    && item.qty() != 0) {
                var shipment = shipmentService.ensureFor(sale);
                // ★비어 있을 때만 채운다 — 발주처 질의 2026-10-26 ①. 자세한 이유는
                //   ShipmentService.applyDeliveryIfBlank/Shipment.fillDeliveryIfBlank 주석 참고.
                if (req.deliveryType() != null || req.receiverName() != null
                        || req.receiverPhone() != null || req.receiverEmail() != null) {
                    shipmentService.applyDeliveryIfBlank(shipment,
                            req.deliveryType(), req.receiverName(), req.receiverPhone(),
                            req.receiverEmail());
                }
                // ★명시적 지정·담당자정보 적용을 끝낸 뒤 기본값을 확정한다(10/27 피드백 §8-6).
                //   담당자정보가 있으면 택배, 그 외엔 화물 — 위 if문을 안 탄 경우(셋 다 null)도
                //   포함해 항상 호출해야 "기본은 화물"이 실제로 적용된다.
                // ★★단, 특약점 사이트 주문(channel=ONLINE)은 담당자정보로 택배를 판정하지 않는다
                //   (발주처 추가요청 J-1 2026-11-03 · 명세 §2-10 "특약점 사이트에서는 고르지 않는다").
                //   그 경로는 담당자정보를 거래처 마스터에서 자동으로 채우므로(10/26 §4) 판정을
                //   그대로 두면 운영 거래처 180곳 중 178곳이 전부 택배가 된다 — §8-6이 버그로
                //   지적한 "전부 택배" 증상 그 자체다. 담당자정보는 그대로 저장되고, 택배로 보낼
                //   건은 물류가 작업요청서에서 바꾼다.
                shipmentService.decideDeliveryTypeIfBlank(shipment,
                        req.channel() != OrderChannel.ONLINE);
                // ★배송지(우편번호·주소)는 발송구분 판정과 무관한 별개 축이라 따로 적용한다
                //   (특약점팀 요청 2026-11-03 §2). 비어 있을 때만 채운다 — 수정(PUT)에서
                //   안 보내면 이미 저장된 배송지가 유지된다.
                shipmentService.applyAddressIfBlank(shipment, req.zipCode(), req.address());
            }

            lines.add(new SalesEntryResponse.Line(salesNo, product.getId(), product.getCode(),
                    item.shipmentType(), r.salesCategory(), item.qty(), supplyAmount, tax, totalAmount, stockBalance));
        }
        // ★재고 경고(음수)를 같은 배열에 합친다 — 화면이 한 곳만 보면 되도록.
        stockWarningCollector.drain().forEach(w -> warnings.add(SalesEntryResponse.Warning.ofStock(w)));
        return new SalesEntryResponse(partner.getId(), partner.getName(),
                entryNo, tradeSeq, lines, warnings);
    }

    /** 매출등록 라인 해석 결과(정가·공급률 자동적용까지 확정된 상태). */
    private record ResolvedItem(SalesEntryRequest.Item item, Product product,
                                SalesCategory salesCategory, int unitPrice, int supplyRate,
                                Integer discountAmount) {
    }

    /**
     * 상품 조회 + 회계구분 룩업 + 정가·공급률 자동적용.
     *
     * <p>공급률 우선순위: <b>입력값 &gt; 거래처별 매핑(거래처×대분류, 34p) &gt; 도서 기본 공급률</b>.
     * 도서 기본값이 마지막 바탕인 이유는, 발주처가 공급률을 거래처구분별 대표값으로만 운영하기
     * 때문이다(자료요청서 1-2). 바탕값이 없으면 등록을 하려고 전 거래처×전 도서 매핑을 깔아야 한다.
     */
    private ResolvedItem resolve(SalesEntryRequest.Item item, Partner partner) {
        Product product = productRepository.findById(item.productId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "상품이 없습니다. id=" + item.productId()));
        SalesCategory salesCategory = SalesCategory.valueOf(
                outTypeLookupService.salesCategoryNameOf(item.shipmentType()));

        Integer unitPrice = (item.unitPrice() != null) ? item.unitPrice() : product.getPrice();
        Integer supplyRate = item.supplyRate();
        if (supplyRate == null) {
            Integer mapped = partnerSupplyRateService.rateFor(product, partner.getId());
            supplyRate = (mapped != null) ? mapped : product.getSupplyRate();
        }
        if (unitPrice == null || supplyRate == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "정가·공급률이 없고 거래처별 단가 매핑도, 도서 기본 공급률도 없습니다. 상품="
                            + product.getCode());
        }
        // 할인액도 같은 우선순위(입력값 > 거래처×대분류 매핑). 있으면 공급률 대신 금액에 쓰인다.
        Integer discount = (item.discountAmount() != null)
                ? item.discountAmount() : partnerSupplyRateService.discountFor(product, partner.getId());
        return new ResolvedItem(item, product, salesCategory, unitPrice, supplyRate, discount);
    }

    /**
     * 매출등록 요청 내 반품(RETURN) 라인의 교재식 <b>초과 확인</b>. 반품 라인이 없으면 조회조차 하지 않는다.
     * 같은 요청의 판매출고(SALE)는 반품가능수량에 선반영 — 최종 장부 기준으로 보므로 라인 순서와 무관.
     *
     * <p>★막지 않고 <b>경고를 모아 돌려준다</b>(발주처 2026-08-31 화면28). {@code consumeReturnable} 참고.
     */
    private List<SalesEntryResponse.Warning> collectReturnWarnings(Long partnerId, List<ResolvedItem> resolved) {
        List<SalesEntryResponse.Warning> warnings = new ArrayList<>();
        boolean hasReturn = resolved.stream().anyMatch(r -> r.salesCategory() == SalesCategory.RETURN);
        if (!hasReturn) {
            return warnings;
        }
        Map<String, Long> returnable = loadReturnable(partnerId);
        for (ResolvedItem r : resolved) {
            if (r.salesCategory() == SalesCategory.SALE) {
                returnable.merge(returnableKey(r.product().getId()), (long) r.item().qty(), Long::sum);
            }
        }
        for (ResolvedItem r : resolved) {
            if (r.salesCategory() == SalesCategory.RETURN) {
                SalesEntryResponse.Warning w =
                        consumeReturnable(returnable, r.product(), r.item().qty());
                if (w != null) {
                    warnings.add(w);
                }
            }
        }
        return warnings;
    }

    /**
     * 반품입고(29p 물류 진입점): 한 트랜잭션으로 매출 반품(RETURN) 라인 생성 + 물류창고 재고 복구.
     * 출고유형은 항상 RETURN(담당자가 선택 안 함). 재고관리 상품만 재고 +복구(모의고사 등은 이벤트 없음).
     * 근거: 요구사항 29p — 매출프로그램 단독 사용 시 반품 등록 원천, 8p 자동이고와 동일한 트랜잭션 원자성.
     */
    @Transactional
    public SalesEntryResponse returnInbound(ReturnInboundRequest req) {
        periodLockService.assertEntryDateAllowed(req.returnDate());
        Partner partner = partnerRepository.findById(req.partnerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "거래처가 없습니다. id=" + req.partnerId()));
        Warehouse warehouse = warehouseRepository.findById(req.warehouseId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "물류창고가 없습니다. id=" + req.warehouseId()));

        String datePart = req.returnDate().format(YYYYMMDD);
        // 반품입고도 한 번에 여러 줄이 들어간다 — 묶음번호·순번을 붙인다(프론트 실측 2026-10-16 B-2).
        String entryNo = entryNumberService.next(req.returnDate());
        int entrySeq = 0;
        // 반품입고도 등록 한 번이 거래 한 건이다 — 같은 규칙으로 거래순번을 붙인다.
        // (반품은 발송을 만들지 않지만, 조회 조건 "거래처+일자+거래순번"이 매출 줄을 본다)
        int tradeSeq = shipmentService.nextTradeSeq(req.partnerId(), req.returnDate());
        List<SalesEntryResponse.Line> lines = new ArrayList<>();
        List<SalesEntryResponse.Warning> warnings = new ArrayList<>();

        // 교재식 반품: 거래처의 도서×정가×공급률별 반품가능수량(누적 출고−기반품) 맵. 한 요청 내 여러 라인은 누적 차감.
        Map<String, Long> returnable = loadReturnable(req.partnerId());

        for (ReturnInboundRequest.Item item : req.items()) {
            Product product = productRepository.findById(item.productId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                            "상품이 없습니다. id=" + item.productId()));

            SalesEntryResponse.Warning w = consumeReturnable(returnable, product, item.qty());
            if (w != null) {
                warnings.add(w);
            }
            // ★재고관리 N 상품을 출고 반품으로 넣으면 **경고만** 띄운다(저장은 된다).
            //   ‼️막지 않는다 — 발주처 2026-11-23 1-2 가 "재고관리 값과 관계없이 모든 상품
            //     등록 가능"이라 여기서 거부하면 그 지시와 정면으로 어긋난다. N 상품은 DSRE 가
            //     수불·작업비를 처리하므로 우리 재고는 움직이지 않고, 담당자가 그 사실을 알아야 할 뿐이다.
            //   ‼️문구는 **발주처 2026-11-24 §2-2 확정문**이다. 11-23 의 옛 문구
            //     ("매출 반품(매출 직접 입력)으로 등록하십시오")를 그대로 두었더니
            //     화면이 등록 **전**에 띄우는 새 문구와 **등록 뒤 서버 경고가 서로 달라**
            //     담당자가 어느 쪽을 믿어야 하는지 알 수 없었다(프론트 지적 2026-11-25 §2).
            //     문구를 바꿀 때는 화면·서버를 **같은 날 함께** 바꿀 것.
            if (!product.isStockManaged()) {
                warnings.add(new SalesEntryResponse.Warning(
                        "STOCK_UNMANAGED_RETURN", product.getId(), product.getCode(),
                        0L, item.qty(), 0L,
                        "이 상품은 재고관리 N이라 출고/반품 조회와 물류 작업비에 반영되지 않습니다."
                                + " 반영이 필요하면 상품의 재고관리를 Y로 바꾼 뒤 등록하세요."));
            }

            // 반품도 출고와 같은 기준으로 계산되어야 한다 — 할인 매출을 정가 기준으로 되돌리면
            // 반품 금액이 원래 판 금액보다 커진다.
            Integer discount = partnerSupplyRateService.discountFor(product, partner.getId());
            Amounts amt = Amounts.of(item.unitPrice(), item.supplyRate(), item.qty(),
                    product.isTaxFree(), item.tax(), discount);
            long supplyAmount = amt.supplyAmount();
            long tax = amt.tax();
            long totalAmount = amt.totalAmount();

            String salesNo = "I-" + datePart + "-" + sequenceService.next(SequenceService.SEQ_INVOICE);

            // 반품 = shipmentType/회계구분 RETURN 고정. 금액·수량은 양수 저장, 리포트가 반품으로 차감.
            Sale sale = Sale.create(salesNo, req.returnDate(), partner, product,
                    SalesType.NORMAL_SALES, ShipmentType.RETURN, SalesCategory.RETURN,
                    item.unitPrice(), item.supplyRate(), item.qty(),
                    supplyAmount, tax, totalAmount, null, item.memo());
            sale.applyDiscount(discount);
            // ★반품도 **창고를 남긴다**. 물건이 그 물류창고로 실제로 돌아왔고(아래에서 재고 +복구),
            //   정본 §3 표가 출고/반품 조회를 "실제로 재고가 **움직인** 출고·반품"으로 정의한다.
            //   ‼️안 남기면 `shippedOnly=true`(창고 필수)가 **반품을 전부 걸러낸다** —
            //     '출고/반품 조회'라는 화면에 반품이 한 줄도 안 나오고, §3-2(반품 음수 표시)도
            //     이야기할 대상이 없어진다. 이관분 반품은 창고가 채워져 있어 드러나지 않았고,
            //     새로 등록한 반품만 조용히 빠졌다(2026-11-02 실측).
            sale.applyWarehouse(warehouse);
            if (item.sourceOutNo() != null && !item.sourceOutNo().isBlank()) {
                sale.linkSourceOut(item.sourceOutNo());
            }
            sale.applyEntry(entryNo, ++entrySeq);
            sale.applyTradeSeq(tradeSeq);
            saleRepository.save(sale);

            // 물류창고 재고 +복구(한 트랜잭션). 재고 미관리 상품(모의고사 등)은 이벤트 없음.
            int stockBalance = 0;
            if (product.isStockManaged()) {
                stockBalance = inventoryService.applyShipment(product, warehouse, item.qty(), TxnType.RETURN,
                        ShipmentType.RETURN, req.returnDate(), salesNo, item.memo());
            }

            lines.add(new SalesEntryResponse.Line(salesNo, product.getId(), product.getCode(),
                    ShipmentType.RETURN, SalesCategory.RETURN, item.qty(), supplyAmount, tax, totalAmount, stockBalance));
        }
        // ★재고 경고(음수)를 같은 배열에 합친다 — 화면이 한 곳만 보면 되도록.
        stockWarningCollector.drain().forEach(w -> warnings.add(SalesEntryResponse.Warning.ofStock(w)));
        return new SalesEntryResponse(partner.getId(), partner.getName(),
                entryNo, tradeSeq, lines, warnings);
    }

    /**
     * 반품가능내역 맵 키: <b>도서 단위</b>.
     *
     * <p>정가·공급률을 키에 넣지 않는다 — 발주처 확정(2026-08-05 데이터구조 확정사항 2.2):
     * "공급률은 원 출고건 값을 기준으로 <b>표시</b>하되, 담당자가 필요 시 <b>수정 가능</b>해야 함(고정·잠금 아님)".
     * 키에 공급률이 있으면 담당자가 값을 바꾸는 순간 원 출고건을 못 찾아 반품이 거부된다(=사실상 잠금).
     * 범위 판정은 "거래처의 그 도서를 얼마나 내보냈나"만 보고, 정가·공급률은 입력값을 그대로 쓴다.
     */
    private static String returnableKey(Long productId) {
        return String.valueOf(productId);
    }

    /**
     * 거래처의 <b>도서별</b> 반품가능수량(누적 판매출고 − 기반품) 맵.
     * 교재식 반품 규칙의 단일 소스 — 반품입고(29p)·매출등록 RETURN 라인이 모두 이걸 쓴다.
     * 같은 도서가 정가·공급률 달리 여러 번 출고됐어도 도서 단위로 합산한다.
     */
    private Map<String, Long> loadReturnable(Long partnerId) {
        Map<String, Long> returnable = new HashMap<>();
        for (ReturnableAgg a : saleRepository.returnableAgg(partnerId, null)) {
            returnable.merge(returnableKey(a.getProductId()),
                    a.getSaleQty() - a.getReturnQty(), Long::sum);
        }
        return returnable;
    }

    /**
     * 반품 1건 <b>초과 여부 확인</b> + 잔여 차감(한 요청 내 여러 라인은 누적 차감).
     *
     * <p>★<b>막지 않는다.</b> 발주처 화면검토(2026-08-31) 화면28 —
     * "출고내역보다 반품 등록 내역이 더 많이 입력되는 경우 <b>경고 알림(alert)</b>을 넣어주시기 바랍니다."
     * 경고를 요구했지 차단을 요구하지 않았고, 같은 회신에서 재고 음수·초과정산 차단도 함께 걷어냈다(§1).
     * 현장에서는 컷오버 전 출고분이나 다른 경로로 나간 물건이 반품으로 들어온다 —
     * 막으면 실제로 들어온 물건을 장부에 못 적는다.
     *
     * <p>대신 <b>초과분을 숨기지 않는다</b>: 응답에 경고를 담고 서버 로그에도 남긴다.
     * 조용히 통과시키면 담당자는 자기가 초과 입력한 줄 모른다.
     *
     * @return 초과했으면 경고, 아니면 null
     */
    private SalesEntryResponse.Warning consumeReturnable(Map<String, Long> returnable,
                                                         Product product, int qty) {
        String key = returnableKey(product.getId());
        long remain = returnable.getOrDefault(key, 0L);
        returnable.put(key, remain - qty);        // 초과분은 음수로 남는다(다음 라인이 이어서 차감)
        if (qty <= remain) {
            return null;
        }
        long over = qty - Math.max(remain, 0L);
        log.warn("반품 초과(차단 안 함, 발주처 2026-08-31): productId={} 반품가능={} 요청={} 초과={}",
                product.getId(), remain, qty, over);
        return new SalesEntryResponse.Warning("RETURN_EXCEEDS",
                product.getId(), product.getCode(), Math.max(remain, 0L), qty, over,
                "반품 수량이 출고 잔여를 초과했습니다. 도서 " + product.getCode()
                        + " → 반품가능 " + Math.max(remain, 0L) + ", 요청 " + qty + " (초과 " + over + ")");
    }

    /**
     * 교재식 반품 가능내역 조회. 거래처(옵션 도서)의 도서×정가×공급률 단위 출고내역과 반품가능수량.
     *
     * <p>정가·공급률은 <b>원 출고건 값을 화면에 표시</b>해 주기 위한 참고값이다.
     * 담당자가 반품 등록 시 다른 값으로 바꿔도 되고(발주처 확정 2.2), 범위 판정은 도서 단위로만 한다.
     */
    @Transactional(readOnly = true)
    public ReturnableResponse returnable(Long partnerId, Long productId) {
        // 도서 단위로 합산한다 — 범위 판정과 같은 기준이어야 화면의 '반품가능'과 실제 허용치가 어긋나지 않는다.
        // 정가·공급률은 그 도서의 출고 중 수량이 가장 많은 건의 값을 대표로 보여 준다(입력 기본값 용도).
        Map<Long, ReturnableResponse.Row> byProduct = new LinkedHashMap<>();
        Map<Long, Long> repQty = new HashMap<>();
        // ★합치기 전의 출고조건별 내역도 같이 담는다. 화면이 "출고조건(정가·공급률)별로 나뉜
        //   내역이 제공되지 않는다"며 비워 두고 있었다(2026-09-16 번들 실측).
        //   원자료가 이미 조건별이라 쿼리를 새로 파지 않는다.
        Map<Long, List<ReturnableResponse.Condition>> conditions = new LinkedHashMap<>();
        for (ReturnableAgg a : saleRepository.returnableAgg(partnerId, productId)) {
            ReturnableResponse.Row prev = byProduct.get(a.getProductId());
            long saleQty = a.getSaleQty() + (prev == null ? 0 : prev.saleQty());
            long returned = a.getReturnQty() + (prev == null ? 0 : prev.returnedQty());
            // 대표 정가·공급률: 출고수량이 가장 큰 건
            boolean takeRep = prev == null || a.getSaleQty() > repQty.getOrDefault(a.getProductId(), 0L);
            Integer unitPrice = takeRep ? a.getUnitPrice() : prev.unitPrice();
            Integer supplyRate = takeRep ? a.getSupplyRate() : prev.supplyRate();
            if (takeRep) {
                repQty.put(a.getProductId(), a.getSaleQty());
            }
            conditions.computeIfAbsent(a.getProductId(), k -> new ArrayList<>())
                    .add(new ReturnableResponse.Condition(
                            a.getUnitPrice(), a.getSupplyRate(), a.getSaleQty(), a.getReturnQty(),
                            splitSalesNos(a.getSourceSalesNos())));
            byProduct.put(a.getProductId(), new ReturnableResponse.Row(
                    a.getProductId(), a.getCatCode(), a.getCatName(),
                    a.getProductCode(), a.getProductName(),
                    unitPrice, supplyRate, saleQty, returned, saleQty - returned,
                    conditions.get(a.getProductId())));
        }
        // ★0만 걸러낸다(더 반품할 것도, 잘못된 것도 없는 도서). **음수는 보여준다** —
        //   반품 초과를 허용한 뒤로(발주처 2026-08-31 화면28) 잔여가 음수가 될 수 있는데,
        //   >0 으로 거르면 초과된 도서가 화면에서 통째로 사라져 담당자가 고칠 방법이 없어진다.
        //   보여야 고친다. (위탁 미결 remainingQty에서 같은 이유로 이미 한 번 고쳤다.)
        List<ReturnableResponse.Row> rows = byProduct.values().stream()
                .filter(r -> r.returnableQty() != 0)
                .toList();
        return new ReturnableResponse(partnerId, rows);
    }

    /**
     * 재고가 움직이는 거래에는 창고가 있어야 한다.
     *
     * <p>창고를 선택으로 연 것은 <b>미출고 매출</b>(문항사용료·학원매출 등) 때문이다 —
     * 실물이 안 나가는 매출이라 창고가 없는 게 맞다.
     * 그런데 정상출고·증정·교사용·반품은 재고가 실제로 움직인다. 창고 없이 받으면
     * <b>재고를 조용히 안 건드리고 매출만 서서</b> 장부가 갈라진다.
     *
     * <p>★재고관리 상품인지까지 본다 — 모의고사처럼 재고를 안 세는 상품만 있는 요청이라면
     * 창고가 없어도 어긋날 게 없다.
     *
     * <p>‼️<b>수량 0 줄도 본다.</b> F-17(수량 없이 금액만 매출)로 넣는 줄은 재고 증감이 0 이라
     * 창고가 없어도 장부가 갈라지지 않는다. 그런데 이 검사가 수량을 보지 않아
     * <b>수량 0 인데 창고를 고르라고 막고 있었다</b>(프론트 실측 2026-11-10 §3).
     * 발주처가 "수량 없이 금액만 등록"을 허용하라고 한 것과 정면으로 어긋난다.
     */
    private void assertWarehouseWhenStockMoves(SalesEntryRequest req, Warehouse warehouse) {
        if (warehouse != null) {
            return;
        }
        for (SalesEntryRequest.Item item : req.items()) {
            // 수량 0 은 재고가 움직이지 않는다 — 창고를 요구할 이유가 없다.
            if (item.qty() == 0) {
                continue;
            }
            // ★★**반품은 창고를 비울 수 있다 = 「매출 반품」**(발주처 2026-11-23 1번 표).
            //   그 표가 매출 반품을 이렇게 적었다 — "재고: **출고 창고 고른 때만** /
            //   출고/반품 조회: 출고 창고 고른 때만 / 통합 매출 조회: 음수 /
            //   재고 영향 없음". 즉 **두 반품을 가르는 값이 곧 출고 창고**다.
            //   창고를 비우면 재고 이벤트가 안 생기고(아래 applyShipment 를 안 탄다),
            //   `shippedOnly` 가 창고를 요구하므로 출고/반품 조회에서도 빠진다.
            //   통합 매출 조회엔 RETURN 이라 음수로 그대로 나온다 — 표와 정확히 같다.
            //   ‼️새 구분값을 만들지 않는다. 만들면 창고와 둘이 돼 "어느 쪽이 진짜냐"가 생긴다.
            if (item.shipmentType() == ShipmentType.RETURN) {
                continue;
            }
            Product p = productRepository.findById(item.productId()).orElse(null);
            if (p != null && p.isStockManaged()) {
                throw new BusinessException(ErrorCode.INVALID_INPUT,
                        "재고가 움직이는 매출은 창고를 지정해야 합니다. 출고 없는 매출(문항사용료 등)과 "
                        + "매출 반품만 창고를 비울 수 있습니다. 상품=" + p.getCode());
            }
        }
    }

    /** 출고유형별 물류재고 증감 부호. 정상출고/증정/교사용=−차감, 반품=+복구. 위탁·취소는 이 API 불가. */
    private int stockDelta(ShipmentType shipmentType, int qty) {
        return switch (shipmentType) {
            case NORMAL_SHIP, GIFT, TEACHER_USE -> -qty;
            case RETURN -> qty;
            case CONSIGN_SHIP -> throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁출고 매출은 위탁정산(/consignment/settle)으로 처리하세요.");
            case CANCEL -> throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "취소는 매출 취소(/sales/{id}/cancel)로 처리하세요.");
        };
    }

    /**
     * 매출 수정(오입력 정정). 근거: 프론트 회신 2026-10-08 [A]2 — 9/27 회의 항목 7·9·12가
     * 모두 「우클릭 [수정]」을 요구하는데 서버에 경로가 없었다.
     *
     * <p>★<b>레거시에는 이 기능이 없다.</b> {@code UC_TabPages.vb:800} 주변에 UPDATE 문이
     * <b>주석 처리</b>돼 있고, 그 안에 당시 개발자 메모가 남아 있다 —
     * "update의 경우에는 생각할게 많다 … 그냥 삭제하고 넣는게 최선인가?".
     * 참고구현이 없으니 아래 선택을 근거와 함께 남긴다.
     *
     * <p>★<b>제자리 수정이다(매출번호를 유지한다).</b> 삭제 후 재등록하면 번호가 바뀌는데,
     * 매출번호에는 이미 <b>거래명세서 · 작업요청서(발송 건) · DSRE 신청번호 · 반품 원출고번호</b>가
     * 매달려 있다. 번호가 바뀌면 그 연결이 전부 끊기고, 특히 이미 출력된 거래명세서와
     * 대조할 수 없게 된다. (폐기는 그런 연결이 없어 삭제+재등록으로 간다 —
     * {@code InventoryService#reviseDisposal} 참고. 같은 기능이 다른 방식인 이유가 거기 있다.)
     *
     * <p><b>거부하는 경우</b>
     * <ul>
     *   <li>마감된 달 → {@code PERIOD_LOCKED}. 신고가 끝난 달의 숫자는 수정이 아니라 취소로 간다.</li>
     *   <li>이미 취소된 매출 → 되돌린 건을 고치면 역분개와 어긋난다.</li>
     *   <li>위탁정산 매출 → 미결원장(총출고=기정산+미결잔여)과 어긋난다. 취소 후 다시 정산해야 한다.</li>
     *   <li>바꿀 항목이 하나도 없음 → 화면 오류다. 조용히 성공으로 돌려주면 담당자는 반영된 줄 안다.</li>
     * </ul>
     *
     * <p>금액은 항상 {@code Amounts} 로 다시 산출한다 — 수량만 바뀌어도 공급가액·총금액이 따라간다.
     * 세액은 자동산출하지 않는다(재무팀 확정): 보내면 그 값, 안 보내면 기존 값 유지.
     */
    @Transactional
    public SaleResponse update(Long id, SaleUpdateRequest req) {
        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "매출이 없습니다. id=" + id));
        if (req.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "바꿀 항목이 없습니다.");
        }
        // ★취소 표시는 **두 칸**을 함께 본다 — 새 방식(반대 기록)은 `canceledByNo` 로 남고
        //   `canceled` 는 켜지 않는다(집계가 그 칸을 「빼라」는 뜻으로 쓰기 때문).
        if (sale.isCanceled() || sale.getCanceledByNo() != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "취소된 매출은 수정할 수 없습니다: " + sale.getSalesNo());
        }
        if (sale.getSalesType() == SalesType.CONSIGN_SALES) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁정산으로 만들어진 매출은 수정할 수 없습니다: " + sale.getSalesNo()
                            + ". 매출 취소(/sales/" + id + "/cancel) 후 다시 정산하세요 — "
                            + "그래야 위탁 미결원장이 함께 맞습니다.");
        }
        periodLockService.assertNotLocked(sale.getSalesDate());

        int oldQty = sale.getQty();
        int newQty = (req.qty() != null) ? req.qty() : oldQty;
        // ★★수량이 **실제로 바뀔 때만** 진행상태를 본다(2026-11-17).
        //   수량은 재고가 움직이는 유일한 칸이다 — `finishUpdate` 가 차액만큼 재고를 보정한다.
        //   ‼️발송완료 건에서 40부를 10부로 고치면 **재고 30부가 돌아오는데 창고엔 없다**
        //     (이미 나갔다). 주문 통째 수정은 막아 뒀는데 **줄 하나만 고치는 길로는 됐다.**
        //   ★금액·공급률·세액·할인액·메모·회차·성적처리·포장구분은 **그대로 열어 둔다** —
        //     재고를 건드리지 않고, 발송 뒤에 금액 오타를 바로잡는 길이 막히면 안 된다
        //     (프론트가 [수정]을 잠그지 않은 이유이기도 하다).
        if (newQty != oldQty) {
            assertQtyEditable(sale);
        }
        Integer unitPrice = (req.unitPrice() != null) ? req.unitPrice() : sale.getUnitPrice();
        Integer supplyRate = (req.supplyRate() != null) ? req.supplyRate() : sale.getSupplyRate();
        Integer discount = (req.discountAmount() != null) ? req.discountAmount() : sale.getDiscountAmount();
        // 세액은 보낸 값 우선, 없으면 기존 값 유지(자동산출 안 함 — 재무팀 확정).
        Integer tax = (req.tax() != null) ? req.tax()
                : ((sale.getTax() == null) ? null : sale.getTax().intValue());
        // ★★금액 산출 입력(수량·정가·공급률·할인액·세액)을 **하나도 안 바꾼 수정**이면
        //   금액을 다시 계산하지 않고 **저장된 값을 그대로 둔다.**
        //
        //   ‼️안 그러면 메모만 고쳐도 금액이 0원이 된다. 이관 자료에 수량·정가·공급률이 0이고
        //     금액만 있는 줄이 있기 때문이다(대부분 지자체 건. 올해 116줄·약 42.9억,
        //     예: DL-364378 47,636,030원 — 프론트 실측 2026-10-23 §5).
        //     0은 null 검사를 통과하므로 Amounts.of(0,0,0) → 0원으로 덮인다.
        //
        //   "보낸 값으로 맞춘다"는 이 API의 규칙은 유지한다 — 금액 입력을 하나라도 보내면
        //   그때는 종전대로 다시 계산한다. 안 보낸 수정에까지 계산을 들이밀 이유가 없다.
        boolean amountInputsChanged = req.qty() != null || req.unitPrice() != null
                || req.supplyRate() != null || req.discountAmount() != null || req.tax() != null;

        String before = summarizeAmounts(sale);
        if (!amountInputsChanged) {
            sale.applyRevision(newQty, unitPrice, supplyRate, discount,
                    sale.getSupplyAmount(), sale.getTax(), sale.getTotalAmount(),
                    (req.memo() != null) ? req.memo() : sale.getMemo(),
                    (req.bookRound() != null) ? req.bookRound() : sale.getBookRound(),
                    (req.procType() != null) ? req.procType() : sale.getProcType(),
                    (req.packType() != null) ? req.packType() : sale.getPackType());
            return finishUpdate(sale, req, id, oldQty, newQty, before);
        }

        if (unitPrice == null || supplyRate == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "정가·공급률이 비어 있어 금액을 다시 계산할 수 없습니다: " + sale.getSalesNo());
        }

        // 면세 상품에 세액이 들어오면 Amounts 가 거부한다(한 곳에서만 판정한다).
        Amounts amt = Amounts.of(unitPrice, supplyRate, newQty, sale.getProduct().isTaxFree(),
                tax, discount);
        sale.applyRevision(newQty, unitPrice, supplyRate, discount,
                amt.supplyAmount(), amt.tax(), amt.totalAmount(),
                (req.memo() != null) ? req.memo() : sale.getMemo(),
                (req.bookRound() != null) ? req.bookRound() : sale.getBookRound(),
                (req.procType() != null) ? req.procType() : sale.getProcType(),
                (req.packType() != null) ? req.packType() : sale.getPackType());

        // ★재고 경고를 응답에 싣는다(프론트 요청 2026-11-17 §6) — 수량을 늘리거나
        //   반품 줄을 되돌리면 재고가 줄어 음수가 될 수 있는데, 지금은 화면이 알 수 없었다.
        return (finishUpdate(sale, req, id, oldQty, newQty, before)).withWarnings(stockWarningCollector.drain());
    }

    /**
     * 매출 수정의 마무리 — 금액 직접입력 반영 · 이력 기록 · 수량 변동분 재고 보정.
     *
     * <p>금액을 다시 계산한 경로와 그대로 둔 경로가 <b>같은 마무리</b>를 타야 한다.
     * 갈라 두면 한쪽에만 재고 보정이나 이력이 빠진다.
     */
    private SaleResponse finishUpdate(Sale sale, SaleUpdateRequest req, Long id,
                                      int oldQty, int newQty, String before) {
        // ‼️from/to 칸은 VARCHAR(30)이라 요약이 안 들어간다(실제로 1406으로 터졌다).
        //   상태축에는 수량만 넣고, 무엇이 어떻게 바뀌었는지는 사유 칸(500)에 전부 적는다.
        // ★공급가액 직접 입력(B-3). 보내면 계산값을 덮는다.
        if (req.supplyAmount() != null) {
            sale.overrideSupplyAmount(req.supplyAmount());
        }

        statusHistoryService.record(StatusEntityType.SALE, sale.getId(), "revised",
                oldQty + "부", newQty + "부",
                "매출 수정(" + sale.getSalesNo() + ") " + before + " → " + summarizeAmounts(sale));

        // ★수량이 바뀌면 재고도 차액만큼 보정한다. 안 하면 장부(매출)와 재고가 갈린다.
        //   ‼️응답을 먼저 만든다 — 보정의 원자적 UPDATE가 영속성 컨텍스트를 비운다(취소와 같은 이유).
        int stockAdj = stockDelta(sale.getShipmentType(), newQty) - stockDelta(sale.getShipmentType(), oldQty);
        saleRepository.flush();
        SaleResponse response = SaleResponse.from(sale, divisionOf(sale));
        if (stockAdj != 0) {
            inventoryService.adjustShipment(
                    inventoryService.stockRefNo(sale.getSalesNo(), sale.getId()), stockAdj,
                    "매출 수정: 수량 " + oldQty + " → " + newQty);
        }
        return response;
    }

    /** 이력에 남길 금액 요약. 수정 전·후를 같은 형식으로 적어야 나중에 대조된다. */
    private static String summarizeAmounts(Sale s) {
        return "수량 " + s.getQty() + " / 정가 " + s.getUnitPrice() + " / 공급률 " + s.getSupplyRate()
                + " / 공급가 " + s.getSupplyAmount() + " / 세액 " + s.getTax()
                + " / 총액 " + s.getTotalAmount();
    }

    /**
     * 매출 취소(논리 취소) + 재고 역분개를 한 트랜잭션으로. 이미 취소된 건은 400.
     * 원출고 이벤트(refNo=매출번호)를 반대 부호로 되돌려 재고 복구 + 수불부 버킷 상쇄.
     * 원출고 이벤트가 없으면(위탁정산 매출 등) 재고는 건드리지 않음.
     */
    @Transactional
    public SaleResponse cancel(Long id, String reason) {
        return cancel(id, reason, null);
    }

    /**
     * 매출 취소 — <b>레거시 「반대 기록」 방식</b>(발주처 2026-12-01 (가) 확정).
     *
     * <p>★★<b>원 행은 그대로 두고, 수량·금액이 반대인 「취소」 행을 새로 넣는다.</b>
     * 전까지는 원 행을 껐는데, 그러면 <b>마감된 달 숫자가 소급해서 바뀌어</b>
     * 마감 후 취소를 막아 둘 수밖에 없었다. 그런데 화면 안내문·프론트 기준안은
     * 「마감 후에도 [취소]를 쓰라」고 말하고 있었다 — 세 군데가 서로 다른 말을 했다.
     *
     * <p>레거시가 답이었다({@code UC_TabPages_IC.vb:1109}) — 별도 취소 행을 INSERT 하고
     * 거래일자는 담당자가 고른다({@code :191}). 조회는 원 행과 취소 행을 함께 세어 상계한다.
     * <b>이관도 이미 그 방식</b>이라(운영 CANCEL 1,236건) 새 규칙이 아니라 <b>맞추는 것</b>이다.
     *
     * <p><b>거래일자 규칙</b>(발주처 2026-12-01)
     * <ul>
     *   <li>기본값 = <b>취소한 날</b></li>
     *   <li>담당자가 고를 수 있다 — 단 <b>마감된 달·입력최소일 이전</b>은 막는다</li>
     *   <li>‼️<b>원 거래일보다 앞설 수 없다</b> — 팔기 전에 취소한 것이 되어 버린다</li>
     * </ul>
     *
     * <p>★<b>마감 검사는 「취소 행의 거래일자」로 본다.</b> 원 거래일로 보면
     * 열린 달에 취소 행을 넣는데도 막혀, 이 방식의 의미가 사라진다.
     *
     * @param cancelDate 취소 행의 거래일자. {@code null} 이면 오늘.
     */
    @Transactional
    public SaleResponse cancel(Long id, String reason, LocalDate cancelDate) {
        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "매출이 없습니다. id=" + id));
        if (sale.getCanceledByNo() != null || sale.isCanceled()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "이미 취소된 매출입니다: " + sale.getSalesNo());
        }
        if (sale.getShipmentType() == com.daesung.sales.salestype.entity.ShipmentType.CANCEL) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "취소 행은 다시 취소할 수 없습니다: " + sale.getSalesNo());
        }

        // ★기본값은 **오늘**. 다만 원 거래일이 아직 오지 않은 건(미래 일자 등록)이면
        //   오늘로 두면 "팔기 전에 취소"가 되므로 **원 거래일**을 쓴다.
        LocalDate today = LocalDate.now();
        LocalDate when = (cancelDate != null) ? cancelDate
                : (today.isBefore(sale.getSalesDate()) ? sale.getSalesDate() : today);
        if (when.isBefore(sale.getSalesDate())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "취소 일자는 원 거래일(" + sale.getSalesDate() + ")보다 앞설 수 없습니다: " + when);
        }
        // ★「취소 행의 거래일자」를 본다 — 원 거래일로 보면 열린 달에 넣는데도 막힌다.
        periodLockService.assertNotLocked(when);
        periodLockService.assertEntryDateAllowed(when);

        String cancelNo = "I-" + when.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
                + "-" + sequenceService.next(SequenceService.SEQ_INVOICE);
        Sale cancelRow = saleRepository.save(Sale.cancelRowOf(sale, cancelNo, when, reason));
        sale.markCanceledBy(cancelNo);

        String note = "매출 취소(" + sale.getSalesNo() + " → " + cancelNo + ")"
                + ((reason == null || reason.isBlank()) ? "" : " — 사유: " + reason.trim());
        statusHistoryService.record(StatusEntityType.SALE, sale.getId(), "canceled",
                false, true, note);
        statusHistoryService.record(StatusEntityType.SALE, cancelRow.getId(), "created",
                null, cancelNo, note);

        // 위탁정산 매출 취소면 미결원장 복원(settled↔remaining 역산). 감사 결함 수정:
        // 이 처리가 없으면 settled_qty가 좌초되어 재정산 불가·재무/물류 desync.
        if (sale.getSalesType() == SalesType.CONSIGN_SALES && sale.getSettlement() != null) {
            sale.getSettlement().getConsignmentOut().unsettle(sale.getSettlement().getSettleQty());
        }

        // 취소 플래그를 먼저 확정(flush)하고 응답을 만든 뒤 역분개.
        // 역분개의 원자적 UPDATE(clearAutomatically)가 세션을 비우므로 순서가 중요.
        saleRepository.flush();
        SaleResponse response = SaleResponse.from(sale, divisionOf(sale));
        // ‼️이관 매출은 재고 이벤트 번호가 `SALE-{id}` 다 — 매출번호로만 찾으면 재고가 안 돌아온다
        //   (InventoryService#stockRefNo 참고).
        inventoryService.reverseShipments(
                inventoryService.stockRefNo(sale.getSalesNo(), sale.getId()), LocalDate.now());

        // ★삭제와 같은 이유로 여기서도 본다(프론트 B-5는 삭제만 말했지만 원인이 같다).
        //   작업요청서 지시 목록은 **취소분도 빼고** 세므로, 한 주문이 통째로 취소되면
        //   똑같이 0줄짜리 지시가 남아 물류가 쌀 것 없는 건을 본다.
        shipmentService.deleteIfEmptied(sale);
        // ★재고 경고를 응답에 싣는다(프론트 요청 2026-11-17 §6) — 수량을 늘리거나
        //   반품 줄을 되돌리면 재고가 줄어 음수가 될 수 있는데, 지금은 화면이 알 수 없었다.
        return (response).withWarnings(stockWarningCollector.drain());
    }

    /**
     * 매출 삭제(마감 前 오입력 정정). 근거: 발주처 회신 2026-08-14 [4] —
     * "마감 확정 前 → 등록담당자가 우클릭 삭제 가능(레거시 수준)".
     *
     * <p>★<b>취소와 다른 축이다.</b> 합치지 말 것 —
     * <ul>
     *   <li><b>취소</b>: 있었던 거래를 되돌림 → 역분개가 장부에 <b>남는다</b>(그게 사실이다).</li>
     *   <li><b>삭제</b>: 애초에 잘못 친 것 → 장부에 <b>남으면 안 된다</b>(없던 거래다).</li>
     * </ul>
     * 한 플래그로 합치면 마감 후 정당한 반품 취소와 오입력이 섞여, 세무 소명 때 가릴 수 없다.
     *
     * <p>★<b>물리삭제하지 않는다.</b> 레거시는 진짜로 지웠지만(`UC_TabPages.vb:543`),
     * 그건 레거시가 재고 잔고를 저장하지 않아 행을 지우면 재고가 저절로 맞았기 때문이다.
     * 우리는 {@code inventory_txn}이 유일 진실이라 같은 행동이 정반대로 작동한다.
     * 담당자가 보는 결과는 같다(목록에서 사라진다) — 복구 가능성만 더 얻는다.
     *
     * <p><b>거부하는 경우</b>
     * <ul>
     *   <li>마감된 달 → {@code PERIOD_LOCKED}. 발주처 확정대로 그때는 취소로 간다.</li>
     *   <li>위탁정산 매출 → 정산 행위의 결과물이지 오입력이 아니다. 취소로 가야
     *       미결원장이 정상 복원된다({@link #cancel}).</li>
     * </ul>
     *
     * <p>★<b>남은 줄이 없으면 작업요청서도 함께 걷어낸다</b>(프론트 B-5).
     * 지시 목록은 매출에서 파생되니 줄은 알아서 빠지지만 <b>발송 건 자체는 남아</b>,
     * 도서 0줄짜리 지시가 알림 배지에 그대로 잡혔다. 발송완료된 건은 건드리지 않는다 —
     * 이미 나간 사실은 매출을 지운다고 없어지지 않는다({@code ShipmentService.deleteIfEmptied}).
     */
    /**
     * 삭제하고 <b>재고 경고를 돌려준다</b>(프론트 요청 2026-11-17 §6).
     *
     * <p>‼️반품 줄을 지우면 <b>재고가 줄어든다</b>(반품으로 들어온 수량을 되돌리므로).
     * 그때 음수가 되는데 지금까지 응답에 경고 칸이 없어 <b>화면이 알 수 없었다.</b>
     *
     * <p>{@link #delete(Long, String)} 를 그대로 호출한다 — 삭제 규칙을 여기서 다시 쓰지 않는다.
     */
    @Transactional
    public List<com.daesung.sales.inventory.dto.StockWarning> deleteWithWarnings(
            Long id, String reason) {
        delete(id, reason);
        return stockWarningCollector.drain();
    }

    @Transactional
    public void delete(Long id, String reason) {
        // ★단건 삭제도 같은 기준이다. 여기를 열어 두면 줄을 하나씩 지워
        //   `deleteEntry` 의 제한을 그대로 빠져나갈 수 있다.
        //   ‼️내부 경로(3-arg, 주문 수정)는 이 검사를 거치지 않는다 —
        //     `replaceEntry` 가 이미 주문 단위로 같은 판정을 끝낸 뒤 호출한다.
        saleRepository.findById(id).ifPresent(sale -> assertEditable(sale, "삭제"));
        delete(id, reason, true);
    }

    /**
     * @param cleanupShipment 마지막 줄이면 발송 건도 걷을지. <b>주문 수정은 false</b> —
     *                        같은 주문이라 발송 건은 그대로 두고 줄만 바꿔야 한다.
     *                        걷었다가 다시 만들면 출력·확인 상태가 날아가고, 발송 묶음 키
     *                        (일자·거래처·학교·분류·거래순번)가 **논리삭제된 행에 잡혀 있어**
     *                        같은 번호로 다시 넣을 수 없다(실제로 유니크 제약에 걸렸다).
     */
    @Transactional
    public void delete(Long id, String reason, boolean cleanupShipment) {
        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "매출이 없습니다. id=" + id));
        periodLockService.assertNotLocked(sale.getSalesDate());

        // ★★취소에 **묶인 줄은 지울 수 없다**(프론트 지적 2026-12-01 ②).
        //   ‼️취소 줄을 지우면 **취소가 말없이 풀린다** — 원 줄만 남아 매출이 되살아나는데
        //     담당자는 "취소 줄 하나 지웠다"고만 안다. 되돌리려면 취소를 풀어야 한다.
        //   ‼️원 줄을 지우면 **음수 취소 줄만 남아** 그 달 매출이 마이너스가 된다.
        //   ★이관된 취소 줄(운영 1,236건)도 같은 이유로 막힌다 — 출고유형으로 판단하므로.
        if (sale.getShipmentType() == com.daesung.sales.salestype.entity.ShipmentType.CANCEL) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "취소 줄은 지울 수 없습니다: " + sale.getSalesNo()
                            + " (지우면 취소가 풀려 원 매출이 되살아납니다)");
        }
        if (sale.getCanceledByNo() != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "이미 취소된 매출은 지울 수 없습니다: " + sale.getSalesNo()
                            + " (취소 전표 " + sale.getCanceledByNo() + " 가 이 줄을 상계하고 있습니다)");
        }

        if (sale.getSalesType() == SalesType.CONSIGN_SALES) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁정산으로 만들어진 매출은 삭제할 수 없습니다. 매출 취소(/sales/" + id
                            + "/cancel)로 처리하세요 — 그래야 위탁 미결원장이 함께 되돌아갑니다.");
        }

        // ‼️지운 내용을 먼저 남긴다. 삭제 후에는 무엇을 지웠는지 이 기록에만 남는다.
        statusHistoryService.record(StatusEntityType.SALE, sale.getId(), "deleted",
                "false", "true", summarize(sale, reason));

        // ‼️매출 삭제 표시를 **먼저** 확정한다. 재고 되돌리기가 원자적 UPDATE라
        //   영속성 컨텍스트를 비우고, 그 뒤에 markDeleted 를 부르면 detached 엔티티에 걸려
        //   조용히 아무 일도 안 일어난다(취소 쪽 주석과 같은 이유).
        sale.markDeleted(currentAuditor.username());
        saleRepository.flush();

        inventoryService.softDeleteByRefNo(
                inventoryService.stockRefNo(sale.getSalesNo(), sale.getId()),
                currentAuditor.username());

        // ★묶여 있던 작업요청서에 남은 줄이 없으면 그 발송 건도 걷어낸다(프론트 B-5).
        //   예전엔 "지시 목록은 매출에서 파생되니 자동으로 빠진다"고 두었는데,
        //   **발송 건 자체는 남아** 도서 0줄짜리 지시가 알림 배지에 잡혔다(21→19).
        if (cleanupShipment) {
            shipmentService.deleteIfEmptied(sale);
        }
    }

    /**
     * 주문(등록 묶음) <b>통째 삭제</b> — {@code DELETE /sales/entries/{entryNo}}(프론트 B-4②).
     *
     * <p>근거: 10/27 명세 §3-6 "이 순번으로 들어가 <b>수정할 수 있게</b> 한다.
     * 레거시 출고 화면의 '거래순번'과 같다(PPT 3)". 레거시({@code UC_TabPages.vb:158~176})는
     * 거래순번 드롭다운에서 기존 번호를 고르면 그 주문을 불러와 통째로 고치거나 지운다.
     *
     * <p>★<b>줄 하나씩 지우는 {@link #delete} 를 그대로 돌린다.</b> 재고 역분개·이력·
     * 빈 작업요청서 정리가 전부 거기 있다 — 여기서 다시 쓰면 둘이 어긋난다.
     * 발송 건은 마지막 줄이 빠질 때 함께 걷힌다({@code deleteIfEmptied}).
     * ‼️레거시도 같은 순서다 — 배송정보를 먼저 정리하고 매출 줄을 지운다
     * ({@code UC_TabPages.vb:526} "꼭! 해당데이터 삭제 전에 반영해야 됨").
     *
     * @return 지운 줄 수
     */
    @Transactional
    public int deleteEntry(String entryNo, String reason) {
        List<Sale> sales = requireEntry(entryNo);
        // ★삭제도 수정과 같은 기준 — 접수완료에서만(PM 전달 2026-11-16 §2).
        //   ‼️한 줄이라도 넘어갔으면 **전체를 거부**한다. 일부만 지우면 같은 주문의
        //     갈린 발송들이 서로 다른 내용을 담는다.
        for (Sale sale : sales) {
            assertEditable(sale, "삭제");
        }
        for (Sale sale : sales) {
            delete(sale.getId(), reason);
        }
        return sales.size();
    }

    /**
     * 매출 <b>여러 건 삭제</b>(발주처 요청 2026-11-17 §2③ — 통합 매출 조회 우클릭 [삭제]).
     *
     * <h3>★하나라도 막히면 아무것도 지우지 않는다</h3>
     * 일부만 지워지면 「매출일괄등록 취소」가 <b>반쯤 남아</b> 더 나쁘다
     * (발주처 권장 · 프론트 찬성). 그래서 <b>검사를 먼저 전부</b> 돌리고,
     * 막힌 건이 하나도 없을 때만 실제로 지운다.
     *
     * <p>★<b>한 트랜잭션</b>이다 — 중간에 실패하면 전부 되돌아간다.
     *
     * <p>★기준은 <b>단건 삭제와 똑같다</b>: 권한 · 마감({@code PERIOD_LOCKED}) ·
     * 접수완료 가드 · 위탁정산 매출 거부. 여기서 따로 판정하지 않고
     * {@link #delete(Long, String)} 가 쓰는 검사를 그대로 호출한다 —
     * 두 경로가 갈리면 "한 건은 되는데 여러 건은 안 되는" 일이 생긴다.
     *
     * @return 막힌 건이 있으면 {@code deleted=0} 과 건별 사유. HTTP 는 200 이다
     *         (기존 일괄 API 와 같은 규칙 — 오류로 주면 화면이 본문을 파싱해야 한다)
     */
    @Transactional
    public com.daesung.sales.sale.dto.SalesBulkDeleteResult bulkDelete(
            com.daesung.sales.sale.dto.SalesBulkDeleteRequest req) {
        List<Long> ids = req.saleIds().stream().distinct().toList();
        List<com.daesung.sales.sale.dto.SalesBulkDeleteResult.Item> blocked = new ArrayList<>();
        List<Sale> targets = new ArrayList<>();

        for (Long id : ids) {
            Sale sale = saleRepository.findById(id).orElse(null);
            if (sale == null) {
                blocked.add(new com.daesung.sales.sale.dto.SalesBulkDeleteResult.Item(
                        id, null, "그 매출이 없습니다(이미 지워졌을 수 있습니다)."));
                continue;
            }
            try {
                assertDeletable(sale);
                targets.add(sale);
            } catch (BusinessException e) {
                blocked.add(new com.daesung.sales.sale.dto.SalesBulkDeleteResult.Item(
                        id, sale.getSalesNo(), e.getMessage()));
            }
        }

        // ‼️막힌 건이 있으면 **아무것도 지우지 않는다.**
        if (!blocked.isEmpty()) {
            return new com.daesung.sales.sale.dto.SalesBulkDeleteResult(
                    ids.size(), 0, blocked.size(), blocked);
        }
        for (Sale sale : targets) {
            delete(sale.getId(), req.reason());
        }
        return new com.daesung.sales.sale.dto.SalesBulkDeleteResult(
                ids.size(), targets.size(), 0, List.of());
    }

    /**
     * 단건 삭제가 거부하는 조건을 <b>지우기 전에</b> 확인한다 — 일괄 삭제의 사전 검사용.
     *
     * <p>‼️{@link #delete(Long, String)} 안의 검사와 <b>같은 것</b>을 봐야 한다.
     * 여기서 빠뜨리면 사전 검사는 통과했는데 실제 삭제가 터져, 한 트랜잭션이
     * 통째로 롤백되고 담당자는 이유를 모른다.
     */
    private void assertDeletable(Sale sale) {
        periodLockService.assertNotLocked(sale.getSalesDate());
        if (sale.getSalesType() == SalesType.CONSIGN_SALES) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁정산으로 만들어진 매출은 삭제할 수 없습니다. 매출 취소로 처리하세요 — "
                            + "그래야 위탁 미결원장이 함께 되돌아갑니다.");
        }
        assertEditable(sale, "삭제");
    }

    /**
     * 주문(등록 묶음) <b>통째 교체</b> — {@code PUT /sales/entries/{entryNo}}(프론트 B-4①).
     *
     * <p>요청 본문은 등록과 같다. <b>등록번호·거래순번은 그대로 두고</b> 줄만 바꾼다 —
     * 담당자가 드롭다운에서 고른 그 번호가 바뀌면 화면이 방금 고친 주문을 다시 못 찾는다.
     *
     * <p>★<b>지우고 다시 넣는다.</b> 줄을 하나씩 맞춰 고치면 수량이 바뀔 때 재고 역분개가
     * 반쪽만 돌고, 줄이 줄거나 늘면 작업요청서가 어긋난다. 삭제·등록은 이미 재고·발송을
     * 끝까지 맞추므로 그 둘을 그대로 이어 붙이는 쪽이 안전하다.
     *
     * <p><b>거부하는 경우</b>(프론트 요청 그대로)
     * <ul>
     *   <li>마감된 달 — 바꾼 뒤 날짜와 원래 날짜 <b>둘 다</b> 본다. 한쪽만 보면
     *       마감월 주문을 열린 달로 옮기는 것으로 빠져나갈 수 있다.</li>
     *   <li><b>「접수완료」가 아닌 주문</b> — 물류가 이미 넘겨받았다(발주처 (가)안
     *       2026-11-16: "출고 담당자가 상품준비중으로 넘기기 전까지 고칠 수 있어야 한다.
     *       상품준비중 이후에는 수정되지 않게"). 되돌려서 고치려면 주문조회의
     *       '선택 건 상태변경'으로 접수완료로 내린 뒤 고친다.</li>
     * </ul>
     */
    @Transactional
    public SalesEntryResponse replaceEntry(String entryNo, SalesEntryRequest req) {
        List<Sale> sales = requireEntry(entryNo);
        Sale first = sales.get(0);

        periodLockService.assertNotLocked(first.getSalesDate());   // 원래 달
        periodLockService.assertNotLocked(req.salesDate());        // 바꾼 뒤 달
        // ★하한은 **날짜를 그 전으로 옮길 때만** 본다(프론트 지적 2026-11-18 §3).
        //   원래 날짜가 그대로 실려 오는 수정(수량·금액만 고치는 경우, 특약점 주문 수정)까지
        //   막으면 "막는 것은 그 날짜로 새로 넣는 것뿐"이라던 약속과 어긋난다 —
        //   11월 말 주문을 12월 초에 고치는 일이 실제로 생긴다.
        if (!req.salesDate().equals(first.getSalesDate())) {
            periodLockService.assertEntryDateFloorOnly(req.salesDate());
        }

        assertEditable(sales);

        Integer tradeSeq = first.getTradeSeq();
        // ★접수경로를 **지우기 전에** 집어 둔다. 매출등록 화면은 이 칸을 보내지 않으므로
        //   그냥 다시 만들면 특약점 주문이 '수기'로 바뀐다(PM 전달 2026-11-16 §3).
        com.daesung.sales.sale.entity.OrderChannel channel = first.getChannel();
        for (Sale sale : sales) {
            // ★발송 건은 **걷지 않는다**(cleanupShipment=false). 같은 주문이라 그대로 두고
            //   줄만 바꿔야 한다 — 걷었다가 다시 만들면 출력·확인 상태가 날아가고,
            //   발송 묶음 키가 논리삭제된 행에 잡혀 있어 같은 번호로 다시 넣을 수 없다.
            delete(sale.getId(), "주문 수정(" + entryNo + ")", false);
        }
        SalesEntryResponse res = createEntries(req, entryNo, tradeSeq, channel);

        // 바꾼 뒤 줄이 줄어 **빈 발송이 생길 수 있다**(예: 두 분류였다가 하나만 남김).
        // 그건 여기서 걷는다 — 쌀 것이 없는 지시가 물류로 넘어가면 안 된다.
        shipmentService.cleanupEmptiedForEntry(entryNo);
        return res;
    }

    /** 그 등록번호의 줄들. 없으면 404 — 드롭다운에 없는 번호를 받은 것이다. */
    private List<Sale> requireEntry(String entryNo) {
        List<Sale> sales = saleRepository.findByEntryNo(entryNo);
        if (sales.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND,
                    "그 등록번호의 주문이 없습니다: " + entryNo);
        }
        return sales;
    }

    /**
     * <b>「접수완료」일 때만</b> 수정을 허용한다(발주처 (가)안 2026-11-16).
     *
     * <p>발송 건은 (일자·거래처·학교·분류·주문)으로 묶이므로 한 주문이 학교·분류 때문에
     * 여러 건으로 갈릴 수 있다 — <b>하나라도 넘어갔으면</b> 막는다. 일부만 고치면
     * 같은 주문의 갈린 건들이 서로 다른 내용을 담는다.
     *
     * <p>★<b>발송 건이 없는 매출은 통과</b>시킨다(매출만·특강·창고없음).
     * 작업요청서를 만들지 않는 매출이라 물류가 넘겨받을 것도 없다.
     *
     * <p>‼️<b>그전엔 발송완료만 막았다.</b> 상품준비중·발송준비중 주문도 고칠 수 있어서
     * 물류가 이미 집고 있는 건이 바뀌었다 — 발주처 지적 그대로다("지금은 … 상품준비중
     * 이후에도 수정된다"). 되돌릴 길은 남겨 둔다: 주문조회에서 접수완료로 내리면 고칠 수 있고,
     * 그렇게 내린 주문은 작업요청서에서 빠진다(물류가 두 번 집지 않는다).
     */
    private void assertEditable(List<Sale> sales) {
        for (Sale sale : sales) {
            assertEditable(sale, "수정");
        }
    }

    /**
     * 한 줄에 대한 같은 판정. <b>삭제도 같은 기준</b>이다(PM 전달 2026-11-16 §2 —
     * "의도 아님. 수정과 같은 기준으로 맞춰 주세요").
     *
     * <p>‼️<b>삭제가 수정보다 느슨하면 안 된다.</b> 고칠 수 없는 주문을 <b>지우고 다시
     * 넣으면</b> 같은 일이 되는데, 그 길이 열려 있으면 수정 제한은 우회로가 있는 장식이 된다.
     * 실제로 발송완료된 매출을 매출 직접 입력 창에서 지울 수 있었다.
     *
     * @param action 거부 문구에 들어갈 동작 이름("수정" / "삭제")
     */
    /**
     * 수량 수정 거부 — <b>발주처가 지정한 문구</b>를 그대로 쓴다(요청 2026-11-17 §4①).
     *
     * <p>‼️문구를 임의로 다듬지 말 것. 화면이 이 문구를 그대로 띄운다(프론트 확인 2026-11-17 §4).
     * 발송완료도 같은 문구로 통일했다 — 담당자에게는 "왜 못 바꾸나"와 "어떻게 하면 되나"가
     * 같고, 상태별로 다른 문구를 주면 화면이 분기해야 한다.
     */
    private void assertQtyEditable(Sale sale) {
        List<com.daesung.sales.logistics.entity.Shipment> shipments =
                shipmentService.shipmentsFor(sale);
        for (com.daesung.sales.logistics.entity.Shipment sh : shipments) {
            if (sh.progressState() != com.daesung.sales.dsre.gateway.OrderState.RECEIVED) {
                throw new BusinessException(ErrorCode.INVALID_INPUT,
                        "주문이 접수완료 상태가 아니라 수량을 바꿀 수 없습니다. "
                                + "수량을 고치려면 주문 조회/등록에서 접수완료로 되돌린 뒤 "
                                + "수정해 주시기 바랍니다.");
            }
        }
    }

    private void assertEditable(Sale sale, String action) {
        // ★★「발송 건이 없는 매출」과 「발송 건을 못 찾음」을 **가른다**(프론트 요청 2026-11-17 §3).
        //   비어 있으면 진짜로 발송이 없는 매출(매출만·특강·창고없음) → 통과.
        //   ‼️예전엔 `findKey`(등록번호 정확일치)로 찾아서, **등록번호가 발송에만 없는 짝**이면
        //     발송준비중인데도 "없음"으로 보고 삭제를 허용했다(운영 #97598).
        //     이제 등록번호가 비어 있는 발송까지 함께 본다 — `shipmentsFor` 주석 참고.
        List<com.daesung.sales.logistics.entity.Shipment> shipments =
                shipmentService.shipmentsFor(sale);
        if (shipments.isEmpty()) {
            return;
        }
        // 하나라도 접수완료가 아니면 막는다. 같은 키의 발송 여럿이 섞여 있으면
        // **가장 진행된 것**이 이유로 나가야 담당자가 무엇 때문에 막혔는지 안다.
        com.daesung.sales.dsre.gateway.OrderState blocking = null;
        for (com.daesung.sales.logistics.entity.Shipment sh : shipments) {
            com.daesung.sales.dsre.gateway.OrderState st = sh.progressState();
            if (st == com.daesung.sales.dsre.gateway.OrderState.RECEIVED) {
                continue;
            }
            if (blocking == null
                    || com.daesung.sales.order.service.OrderProgress.rankOf(st)
                            > com.daesung.sales.order.service.OrderProgress.rankOf(blocking)) {
                blocking = st;
            }
        }
        if (blocking == null) {
            return;
        }
        if (blocking == com.daesung.sales.dsre.gateway.OrderState.SHIPPED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "이미 발송완료된 주문입니다. " + action + "할 수 없습니다 — "
                            + "물건이 나간 뒤라 줄을 바꾸면 나간 것과 장부가 갈립니다. "
                            + "반품 또는 매출 취소로 처리하세요.");
        }
        throw new BusinessException(ErrorCode.INVALID_INPUT,
                "접수완료 상태일 때만 " + action + "할 수 있습니다. 현재 상태=" + blocking.label() + " — "
                        + "주문조회의 '선택 건 상태변경'으로 접수완료로 되돌린 뒤 처리하거나, "
                        + "반품 또는 매출 취소로 처리하세요.");
    }

    /** 요청에 위탁출고가 섞여 있나. */
    private static boolean hasConsignShip(SalesEntryRequest req) {
        return req.items() != null && req.items().stream()
                .anyMatch(i -> i.shipmentType() == ShipmentType.CONSIGN_SHIP);
    }

    /**
     * 주문 등록으로 들어온 <b>위탁출고</b>를 위탁 경로로 넘긴다(명세 §4-1, 프론트 C-1).
     *
     * <p>★매출등록 요청에는 창고가 <b>하나</b>(출고 창고)인데 위탁출고는
     * <b>물류창고 → 위탁창고</b> 두 곳이 필요하다. 도착 창고는 창고 마스터의
     * <b>소속거래처</b>로 찾는다(정본 32p 확장).
     *
     * <p><b>거부하는 경우</b> — 조용히 넘기면 물건이 엉뚱한 창고로 간다.
     * <ul>
     *   <li>위탁출고와 다른 출고유형을 <b>한 번에 섞어</b> 보냄 — 흐름이 다르다(미결 vs 매출)</li>
     *   <li>그 거래처의 위탁창고가 <b>없음</b> 또는 <b>둘 이상</b></li>
     *   <li>출고 창고 미지정 — 위탁출고는 실물이 나가므로 어디서 나가는지 있어야 한다</li>
     * </ul>
     */
    private SalesEntryResponse consignEntries(SalesEntryRequest req) {
        boolean allConsign = req.items().stream()
                .allMatch(i -> i.shipmentType() == ShipmentType.CONSIGN_SHIP);
        if (!allConsign) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁출고는 다른 출고유형과 같이 등록할 수 없습니다 — 흐름이 다릅니다"
                            + "(위탁은 미결로 남고 정산에서 매출이 확정됩니다). 따로 등록하세요.");
        }
        if (req.warehouseId() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁출고는 출고 창고를 지정해야 합니다 — 실물이 나가는 거래입니다.");
        }
        List<Warehouse> consignWarehouses =
                warehouseRepository.findConsignWarehouses(req.partnerId());
        if (consignWarehouses.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "그 거래처의 위탁창고가 없습니다. 창고관리에서 **소속거래처**를 그 거래처로 둔"
                            + " 위탁창고를 먼저 등록하세요.");
        }

        // ★화면이 고른 위탁창고를 받는다(프론트 전달 2026-11-12 §4).
        //   예전엔 서버가 혼자 정해서, 위탁창고가 2곳 이상인 거래처는 등록 자체가 막혔다.
        //   ‼️그 거래처의 위탁창고가 맞는지 반드시 확인한다 — 남의 위탁창고로 물건이 넘어가면
        //     미결원장이 엉뚱한 거래처에 선다. 화면 값을 그대로 믿으면 안 된다.
        Warehouse consignWarehouse;
        if (req.consignWarehouseId() != null) {
            consignWarehouse = consignWarehouses.stream()
                    .filter(w -> req.consignWarehouseId().equals(w.getId()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT,
                            "그 거래처의 위탁창고가 아닙니다. 창고관리에서 **소속거래처**가"
                                    + " 이 거래처인 위탁창고만 고를 수 있습니다."));
        } else if (consignWarehouses.size() > 1) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "그 거래처의 위탁창고가 " + consignWarehouses.size() + "개입니다 — 어디로 보낼지"
                            + " 정할 수 없습니다. 출고 창고에서 위탁창고를 직접 고르세요.");
        } else {
            consignWarehouse = consignWarehouses.get(0);
        }

        List<ConsignmentOutRequest.Item> items = new ArrayList<>();
        for (SalesEntryRequest.Item i : req.items()) {
            items.add(new ConsignmentOutRequest.Item(i.productId(), i.qty(),
                    i.unitPrice(), i.supplyRate(), i.discountAmount()));
        }
        // 학교는 위탁출고 요청 자체가 건 단위라 품목 하나의 값을 쓴다
        // (한 번의 위탁출고는 한 거래처·한 학교로 나간다 — ConsignmentOut.schoolCode는
        //  행 단위라 원래 더 세밀하게 담을 수 있지만, 이 입구(DTO)는 건 단위라 거기까지는 못 받는다).
        // ‼️품목마다 학교가 **다르면 거부**한다. 조용히 첫 품목 것만 쓰면 나머지 품목은
        //   엉뚱한 학교로 적힌 채 나간다 — 조용히 틀리는 것보다 거부가 안전하다.
        java.util.Set<String> distinctSchools = req.items().stream()
                .map(SalesEntryRequest.Item::schoolCode)
                .filter(c -> c != null && !c.isBlank())
                .collect(java.util.stream.Collectors.toSet());
        if (distinctSchools.size() > 1) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "위탁출고는 한 건에 학교를 하나만 담을 수 있습니다 — 품목마다 학교가 다릅니다("
                            + String.join(", ", distinctSchools) + "). 학교별로 나눠 등록하세요.");
        }
        SalesEntryRequest.Item first = req.items().get(0);
        ConsignmentOutResponse out = consignmentService.consignmentOut(new ConsignmentOutRequest(
                req.salesDate(), req.partnerId(), req.warehouseId(),
                consignWarehouse.getId(), first.schoolCode(), first.schoolName(), items));

        List<SalesEntryResponse.Line> lines = new ArrayList<>();
        for (ConsignmentOutResponse.Line l : out.items()) {
            // 금액은 0이다 — 위탁출고는 **매출이 아니라 미결**이고, 금액은 정산에서 정해진다.
            // 번호 자리에는 매출번호 대신 **위탁출고번호(OUT-)** 를 담는다.
            lines.add(new SalesEntryResponse.Line(l.sourceOutNo(), l.productId(), l.productCode(),
                    ShipmentType.CONSIGN_SHIP, SalesCategory.SALE,
                    l.qty(), 0L, 0L, 0L, l.toBalance()));
        }
        // ‼️위탁출고는 **매출이 아니다** — 미결로 남고 정산에서 확정된다. 등록번호·거래순번은
        //   매출 묶음 번호라 여기서는 비운다(출고번호 OUT- 가 그 자리를 한다).
        return new SalesEntryResponse(out.partnerId(), out.partnerName(), null, null,
                lines, List.of());
    }

    /**
     * 묶음 합계(프론트 B-3) — 화면이 소계 행을 붙이는 데 쓴다.
     *
     * <p>★조건 해석은 {@link #search} 와 <b>한 글자도 다르지 않아야</b> 한다. 그래서
     * 거래분류→회계구분 변환 같은 앞단 처리를 그대로 거치고, 리포지토리도 같은 WHERE 절
     * 상수를 공유한다. 목록과 소계가 다른 집합을 세면 화면에서 합이 안 맞는다.
     */
    @Transactional(readOnly = true)
    public List<GroupTotalResponse> groupTotals(String groupBy, LocalDate from, LocalDate to,
                                                List<SalesCategory> salesCategories,
                                                List<TradeClass> tradeClasses,
                                                List<ShipmentType> shipmentTypes,
                                                List<Long> partnerIds,
                                                List<Long> warehouseIds,
                                                List<String> schoolCodes,
                                                List<String> divisionCodes,
                                                List<Long> productIds,
                                                List<String> partnerSchools,
                                                List<String> salesChannels,
                                                String keyword,
                                                Integer tradeSeq,
                                                boolean shippedOnly,
                                                boolean includeCanceled,
                                                boolean couponCount) {
        CategoryFilter cf = resolveCategories(salesCategories, tradeClasses);
        if (!cf.possible()) {
            return List.of();   // 입고·폐기만 골랐다 — 매출 원장에 없다
        }
        List<SalesCategory> categories = cf.categories();
        String norm = com.daesung.sales.common.query.Keywords.norm(keyword);
        String kw = (norm == null) ? null : "%" + norm + "%";
        // ‼️대소문자 변환을 쓰지 않는다 — `equalsIgnoreCase` 도 `toUpperCase(Locale.ROOT)` 도
        //   정적분석(FindSecBugs IMPROPER_UNICODE)이 잡는다. 제외하지 않는 것이 이 프로젝트 규율이라
        //   **상수와 정확히 일치**로 간다(자재구분 '책자'에서 쓴 그 방식). 값은 둘뿐이고
        //   Swagger 에 대문자로 적혀 있다.
        boolean byDate = "DATE".equals(groupBy);
        // ★도서별(발주처 2026-11-23 7번) — 레거시처럼 도서명 옆에 수량을 붙인다.
        //   같은 엔드포인트라 `shippedOnly` 가 그대로 먹는다 = **화면마다 그 화면 기준**이다
        //   (출고/반품 = 재고가 움직인 수량, 통합 매출 = 매출 수량). 발주처 요구 그대로다.
        boolean byProduct = "PRODUCT".equals(groupBy);

        List<Object[]> rows = byProduct
                ? saleRepository.groupTotalsByProduct(from, to,
                        MultiSelect.isAny(categories),
                        MultiSelect.orPlaceholder(categories, SalesCategory.SALE),
                        MultiSelect.isAny(shipmentTypes),
                        MultiSelect.orPlaceholder(shipmentTypes, ShipmentType.NORMAL_SHIP),
                        MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                        MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                        MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                        MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                        MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                        MultiSelect.isAny(normalizePairs(partnerSchools)),
                        MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                        MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                        MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"),
                        kw, tradeSeq, shippedOnly, lectureDivisionCodes(), includeCanceled,
                        couponCount)
                : byDate
                ? saleRepository.groupTotalsByDate(from, to,
                        MultiSelect.isAny(categories),
                        MultiSelect.orPlaceholder(categories, SalesCategory.SALE),
                        MultiSelect.isAny(shipmentTypes),
                        MultiSelect.orPlaceholder(shipmentTypes, ShipmentType.NORMAL_SHIP),
                        MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                        MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                        MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                        MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                        MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                        MultiSelect.isAny(normalizePairs(partnerSchools)),
                        MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                        MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                        MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"),
                        kw, tradeSeq, shippedOnly, lectureDivisionCodes(), includeCanceled,
                        couponCount)
                : saleRepository.groupTotalsByPartner(from, to,
                        MultiSelect.isAny(categories),
                        MultiSelect.orPlaceholder(categories, SalesCategory.SALE),
                        MultiSelect.isAny(shipmentTypes),
                        MultiSelect.orPlaceholder(shipmentTypes, ShipmentType.NORMAL_SHIP),
                        MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                        MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                        MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                        MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                        MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                        MultiSelect.isAny(normalizePairs(partnerSchools)),
                        MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                        MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                        MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"),
                        kw, tradeSeq, shippedOnly, lectureDivisionCodes(), includeCanceled,
                        couponCount);

        // 키 순서를 쿼리가 정한 그대로 유지한다 — 여기서 다시 정렬하면 화면 소계 순서가 바뀐다.
        Map<String, long[]> merged = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (Object[] r : rows) {
            String key = String.valueOf(r[0]);
            names.putIfAbsent(key, String.valueOf(r[1]));
            merged.computeIfAbsent(key, k -> new long[4]);
            long[] v = merged.get(key);
            v[0] += ((Number) r[2]).longValue();
            v[1] += ((Number) r[3]).longValue();
            v[2] += ((Number) r[4]).longValue();
            v[3] += ((Number) r[5]).longValue();
        }

        // ★출고/반품 조회일 때는 **위탁 미결도 더한다** — 목록이 그 줄을 함께 보여주기 때문이다
        //   (§4-3·§4-4). 안 더하면 위탁 줄만 있는 거래처가 합계에서 통째로 빠진다
        //   (프론트 실측 2026-11-02 I-4: 리브커넥스 70부·마이맥북스 10부가 0으로 나왔다).
        //   ‼️금액은 더하지 않는다 — 위탁출고는 매출이 아직 서지 않았다(미결).
        if (shippedOnly) {
            boolean outOk = consignOutOk(categories, shipmentTypes);
            boolean retOk = consignRetOk(categories, shipmentTypes);
            List<Object[]> cons = byProduct
                    ? saleRepository.consignGroupTotalsByProduct(from, to,
                            MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                            MultiSelect.isAny(schoolCodes),
                            MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                            MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                            MultiSelect.isAny(divisionCodes),
                            MultiSelect.orPlaceholder(divisionCodes, "\u0000"), kw,
                            outOk, MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                            MultiSelect.isAny(normalizePairs(partnerSchools)),
                            MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                            MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                            MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq)
                    : byDate
                    ? saleRepository.consignGroupTotalsByDate(from, to,
                            MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                            MultiSelect.isAny(schoolCodes),
                            MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                            MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                            MultiSelect.isAny(divisionCodes),
                            MultiSelect.orPlaceholder(divisionCodes, "\u0000"), kw,
                            outOk, MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                            MultiSelect.isAny(normalizePairs(partnerSchools)),
                            MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                            MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                            MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq)
                    : saleRepository.consignGroupTotalsByPartner(from, to,
                            MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                            MultiSelect.isAny(schoolCodes),
                            MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                            MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                            MultiSelect.isAny(divisionCodes),
                            MultiSelect.orPlaceholder(divisionCodes, "\u0000"), kw,
                            outOk, MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                            MultiSelect.isAny(normalizePairs(partnerSchools)),
                            MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                            MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                            MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq);
            for (Object[] r : cons) {
                String key = String.valueOf(r[0]);
                names.putIfAbsent(key, String.valueOf(r[1]));
                merged.computeIfAbsent(key, k -> new long[4])[0] += ((Number) r[2]).longValue();
            }
            // ★위탁 **반품** 줄도 더한다(2026-12-08) — 목록엔 나오는데 소계엔 없어 「반품만」 소계가 어긋났다.
            List<Object[]> rets = byProduct
                    ? saleRepository.consignReturnGroupTotalsByProduct(from, to,
                            MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                            MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                            MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                            MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                            kw,
                            retOk, MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                            MultiSelect.isAny(normalizePairs(partnerSchools)),
                            MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                            MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                            MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq)
                    : byDate
                    ? saleRepository.consignReturnGroupTotalsByDate(from, to,
                            MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                            MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                            MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                            MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                            kw,
                            retOk, MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                            MultiSelect.isAny(normalizePairs(partnerSchools)),
                            MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                            MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                            MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq)
                    : saleRepository.consignReturnGroupTotalsByPartner(from, to,
                            MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                            MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                            MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                            MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                            kw,
                            retOk, MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                            MultiSelect.isAny(normalizePairs(partnerSchools)),
                            MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                            MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                            MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq);
            for (Object[] r : rets) {
                String key = String.valueOf(r[0]);
                names.putIfAbsent(key, String.valueOf(r[1]));
                merged.computeIfAbsent(key, k -> new long[4])[0] += ((Number) r[2]).longValue();
            }
        }

        List<GroupTotalResponse> out = new ArrayList<>(merged.size());
        for (Map.Entry<String, long[]> e : merged.entrySet()) {
            long[] v = e.getValue();
            out.add(new GroupTotalResponse(e.getKey(), names.get(e.getKey()),
                    v[0], v[1], v[2], v[3]));
        }
        return out;
    }

    /**
     * 대분류가 <b>특강</b>인 세부구분 코드들. 출고/반품 조회에서 특강을 빼는 데 쓴다.
     *
     * <p>★구현은 {@link SalesDivisionService#lectureDivisionCodes()}로 옮겼다 —
     * <b>물류 작업비</b>도 같은 목록을 써야 한다(§10 "출고/반품 조회의 출고 수량"). 여기
     * private 으로 두는 동안 물류비는 특강을 아예 안 걸렀다.
     */
    private List<String> lectureDivisionCodes() {
        return salesDivisionService.lectureDivisionCodes();
    }

    /**
     * 거래분류 축과 회계구분 축을 합쳐 <b>실제로 걸 회계구분</b>을 정한다.
     *
     * <p>둘을 같이 주면 <b>교집합</b>이다 — 다른 질문에 답하는 별개 축이라 둘 다 만족해야 한다.
     * 입고·폐기는 매출 원장에 없으므로 떨어뜨린다.
     *
     * <p>★목록({@code search})과 묶음 합계({@code groupTotals})가 <b>같은 해석</b>을 쓰도록
     * 빼냈다. 복사해 두면 한쪽만 고쳐져 소계가 목록과 다른 집합을 센다.
     *
     * <p>‼️<b>{@code null} 을 신호로 쓰지 않는다.</b> "거르지 않음"도 null 이라 한 번 섞었더니
     * <b>조건 없이 조회하면 빈 결과</b>가 나왔다(이 리팩터링에서 실제로 그랬다).
     * "있을 수 없음"은 {@code possible=false} 로만 말한다.
     */
    private record CategoryFilter(boolean possible, List<SalesCategory> categories) {
        static final CategoryFilter IMPOSSIBLE = new CategoryFilter(false, List.of());

        static CategoryFilter of(List<SalesCategory> c) {
            return new CategoryFilter(true, c);
        }
    }

    private static CategoryFilter resolveCategories(List<SalesCategory> salesCategories,
                                                    List<TradeClass> tradeClasses) {
        if (MultiSelect.isAny(tradeClasses)) {
            return CategoryFilter.of(salesCategories);
        }
        List<SalesCategory> mapped = new ArrayList<>();
        for (TradeClass tc : tradeClasses) {
            SalesCategory m = tc.toSalesCategory();
            if (m != null && !mapped.contains(m)) {
                mapped.add(m);
            }
        }
        if (mapped.isEmpty()) {
            return CategoryFilter.IMPOSSIBLE;
        }
        if (!MultiSelect.isAny(salesCategories)) {
            mapped.retainAll(salesCategories);
            if (mapped.isEmpty()) {
                return CategoryFilter.IMPOSSIBLE;
            }
        }
        return CategoryFilter.of(mapped);
    }

    /** 판매채널 조건에 '미분류'가 섞여 있나. 레거시가 별도 분기로 처리하는 값이다(조회.vb:1205). */
    private static boolean hasUnclassifiedChannel(List<String> channels) {
        return channels != null && channels.stream().anyMatch(SaleService::isUnclassified);
    }

    /**
     * '미분류'를 뺀 실제 채널명만. 섞어서 {@code in} 에 넣으면 영원히 안 걸린다 —
     * 미분류는 값이 <b>NULL·공백</b>이라 같다고 비교할 대상이 없다.
     */
    private static List<String> namedChannels(List<String> channels) {
        if (channels == null) {
            return null;
        }
        List<String> named = channels.stream().filter(c -> !isUnclassified(c)).toList();
        return named.isEmpty() ? null : named;
    }

    private static boolean isUnclassified(String c) {
        if (c == null || c.isBlank()) {
            return true;
        }
        String v = c.trim();
        return "미분류".equals(v) || "< 미분류 >".equals(v);
    }

    /**
     * {@code group_concat} 결과를 목록으로 푼다. 값이 없으면 <b>빈 목록</b>이다 —
     * null 을 내리면 전역 {@code NON_NULL} 설정 때문에 키 자체가 사라져,
     * 화면이 "필드가 없다"로 읽는다(이 프로젝트에서 세 번 겪었다).
     */
    private static List<String> splitSalesNos(String concatenated) {
        if (concatenated == null || concatenated.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(concatenated.split(","))
                .map(String::trim).filter(x -> !x.isEmpty()).distinct().sorted().toList();
    }

    /** 삭제 이력에 남길 요약 — 나중에 "무엇을 지웠나"에 답할 수 있어야 한다. */
    private static String summarize(Sale sale, String reason) {
        return "매출 삭제(" + sale.getSalesNo() + ") "
                + sale.getPartner().getName() + " / " + sale.getProduct().getCode()
                + " " + sale.getQty() + "부 / 공급가 " + sale.getSupplyAmount()
                + " / 매출일 " + sale.getSalesDate()
                // 9/27 회의(A-3)로 사유 칸이 화면에서 빠져 빈 값이 정상이 됐다.
                // 그래도 "null"이 찍히게 두지 않는다 — 이력을 읽는 사람이 버그로 읽는다.
                + " — 사유: " + ((reason == null || reason.isBlank()) ? "(사유 미입력)" : reason.trim());
    }

    /**
     * 통합 매출 조회(7p 출고/반품조회 · 12p 통합매출조회 공용). <b>세 축 모두 다중선택</b>이다
     * (발주처 화면검토 2026-08-31 화면3 — "무상/유상/반품/입고 중복선택 체크박스").
     *
     * <p><b>거래분류</b>(표준 4축 중 첫째)로도 거를 수 있다. 다중선택이 되면서 규칙이 둘 생겼다 —
     * <ul>
     *   <li><b>입고·폐기는 골라도 무시</b>한다. 매출 원장에 대응이 없는 값이다(재고 원장의 거래).
     *       '무상 + 입고'를 고른 담당자는 무상은 보고 싶은 것이지, 입고가 섞였다고 무상까지
     *       사라지길 바라지 않는다. 단 <b>입고·폐기만</b> 골랐다면 남는 조건이 없으므로 빈 결과다 —
     *       전체를 주면 '폐기'로 걸렀는데 매출이 잔뜩 나오는 꼴이 된다.</li>
     *   <li>거래분류와 구분(상세)을 <b>같이</b> 주면 <b>교집합</b>이다. 둘은 다른 질문에 답하는
     *       별개 축이라 둘 다 만족해야 한다. 교집합이 비면 빈 결과다.</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public PageResponse<SaleResponse> search(LocalDate from, LocalDate to,
                                             List<SalesCategory> salesCategories,
                                             List<TradeClass> tradeClasses,
                                             List<ShipmentType> shipmentTypes,
                                             List<Long> partnerIds,
                                             List<Long> warehouseIds,
                                             List<String> schoolCodes,
                                             List<String> divisionCodes,
                                             List<Long> productIds,
                                             List<String> partnerSchools,
                                             List<String> salesChannels,
                                             String keyword,
                                             Integer tradeSeq,
                                             boolean shippedOnly,
                                             boolean couponCount,
                                             boolean includeCanceled, Pageable pageable) {
        CategoryFilter cf = resolveCategories(salesCategories, tradeClasses);
        if (!cf.possible()) {
            return PageResponse.of(Page.empty(pageable));   // 입고·폐기만 골랐다 / 교집합이 빔
        }
        List<SalesCategory> categories = cf.categories();
        // 세부구분 마스터는 몇 줄이라 한 번에 읽어 맵으로 쓴다 — 행마다 조회하면 목록 한 장에 수백 번이 된다.
        Map<String, SalesDivision> divisions = new HashMap<>();
        for (SalesDivision d : salesDivisionRepository.findAll()) {
            divisions.put(d.getCode(), d);
        }
        // 키워드는 소문자 + 양쪽 와일드카드. 공백만 들어오면 조건에서 뺀다 —
        // 빈 검색어로 전체가 사라지면 담당자는 데이터가 없는 줄 안다.
        String kw = (keyword == null || keyword.isBlank())
                ? null : "%" + keyword.trim().toLowerCase(java.util.Locale.ROOT) + "%";

        // ★출고/반품 조회는 **매출 + 위탁 미결**을 함께 본다(명세 §4-3·§4-4, 프론트 C-3·C-4).
        //   위탁출고도 실제 출고이고, 정산 여부와 무관하게 **원출고 수량**으로 보여야 한다.
        if (shippedOnly) {
            return searchShipped(from, to, categories, shipmentTypes, partnerIds, warehouseIds,
                    schoolCodes, divisionCodes, productIds, partnerSchools, salesChannels,
                    kw, tradeSeq, couponCount, includeCanceled, pageable);
        }

        Page<Sale> page = saleRepository.search(from, to,
                MultiSelect.isAny(categories),
                MultiSelect.orPlaceholder(categories, SalesCategory.SALE),
                MultiSelect.isAny(shipmentTypes),
                MultiSelect.orPlaceholder(shipmentTypes, ShipmentType.NORMAL_SHIP),
                MultiSelect.isAny(partnerIds),
                MultiSelect.orPlaceholder(partnerIds, 0L),
                MultiSelect.isAny(warehouseIds),
                MultiSelect.orPlaceholder(warehouseIds, 0L),
                MultiSelect.isAny(schoolCodes),
                MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                MultiSelect.isAny(divisionCodes),
                MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                MultiSelect.isAny(productIds),
                MultiSelect.orPlaceholder(productIds, 0L),
                MultiSelect.isAny(partnerSchools),
                MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                MultiSelect.isAny(salesChannels),
                hasUnclassifiedChannel(salesChannels),
                MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"),
                kw, tradeSeq,
                // ★출고/반품 조회 전용 조건(프론트 B-1). 특강은 **대분류**로 가르므로
                //   그 대분류에 속한 세부구분 코드를 모아 넘긴다 — 쿼리가 대분류를 모른다.
                shippedOnly, lectureDivisionCodes(),
                includeCanceled, pageable);
        // ★학교/학원 구분은 매출 원장에 없다 — 학교 마스터에서 붙인다.
        //   페이지 안의 학교코드만 모아 **한 번에** 조회한다(행마다 조회하면 N+1이다).
        //   ‼️마스터에 없는 코드는 그냥 null 로 둔다. 거기서 막으면 과거 매출이 조회에서 사라진다.
        Map<String, com.daesung.sales.school.entity.SchoolType> schoolTypes = schoolTypesOf(page);
        Map<String, String> schoolNames = schoolNamesOf(page);
        Map<String, String> channels = salesChannelsOf(page);
        return PageResponse.of(page.map(s -> toResponse(s, divisions, schoolTypes,
                schoolNames, channels, couponCount)));
    }

    /**
     * 출고/반품 조회 — <b>매출 + 위탁 미결</b>을 한 번에 페이징한다
     * (10/27 명세 §4-3·§4-4, 프론트 C-3·C-4).
     *
     * <p>§4-3 "위탁출고도 실제 출고다. <b>정산과 관계없이 등록(출고) 시점에</b> 잡혀야 한다" ·
     * §4-4 "미결잔고 50 중 40을 정산 확정하면 <b>출고/반품에는 50부</b>(실제 출고)가 있어야 한다.
     * 정산 확정은 매출 확정이므로 <b>통합 매출에만</b> 반영한다".
     *
     * <p>★<b>DB가 합치고 DB가 페이징한다.</b> HQL {@code union all} 로 (출처, id)만 받아
     * 자바에서 엔티티를 붙인다. 메모리에서 합치면 매출 33만 건을 다 올려야 하고,
     * 페이지마다 위탁 행이 중복되거나 빠진다.
     *
     * <p>‼️<b>계획서가 여기서 틀렸던 것</b> — 처음엔 "완전정산되면 위탁 행을 숨긴다"고 적었는데,
     * §4-4 는 <b>실제 출고 50</b>이다. 다 팔렸어도 "그날 50부가 나갔다"는 사실은 남아야 한다.
     * 숨기면 출고 기록이 통째로 사라진다.
     */
    private PageResponse<SaleResponse> searchShipped(LocalDate from, LocalDate to,
                                                     List<SalesCategory> categories,
                                                     List<ShipmentType> shipmentTypes,
                                                     List<Long> partnerIds, List<Long> warehouseIds,
                                                     List<String> schoolCodes,
                                                     List<String> divisionCodes,
                                                     List<Long> productIds,
                                                     List<String> partnerSchools,
                                                     List<String> salesChannels,
                                                     String kw, Integer tradeSeq,
                                                     boolean couponCount, boolean includeCanceled,
                                                     Pageable pageable) {
        List<String> lectures = lectureDivisionCodes();
        // ‼️**정렬 없는 Pageable 로 넘긴다.** Spring Data 가 Pageable 의 정렬을 union 뒤에
        //   덧붙이는데(`order by rdate desc, rid desc, s.id asc`), union 밖에서는 `s` 별칭이
        //   없어 쿼리 해석이 통째로 깨진다. 정렬은 HQL 안에 이미 있다(일자 내림차순).
        Pageable rowPage = org.springframework.data.domain.PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize());
        List<Object[]> rows = saleRepository.searchShippedRows(from, to,
                MultiSelect.isAny(categories),
                MultiSelect.orPlaceholder(categories, SalesCategory.SALE),
                MultiSelect.isAny(shipmentTypes),
                MultiSelect.orPlaceholder(shipmentTypes, ShipmentType.NORMAL_SHIP),
                MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                MultiSelect.isAny(normalizePairs(partnerSchools)),
                MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"),
                kw, tradeSeq, true, lectures, includeCanceled,
                consignOutOk(categories, shipmentTypes), consignRetOk(categories, shipmentTypes), rowPage);

        long total = saleRepository.countShippedSales(from, to,
                MultiSelect.isAny(categories),
                MultiSelect.orPlaceholder(categories, SalesCategory.SALE),
                MultiSelect.isAny(shipmentTypes),
                MultiSelect.orPlaceholder(shipmentTypes, ShipmentType.NORMAL_SHIP),
                MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                MultiSelect.isAny(normalizePairs(partnerSchools)),
                MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"),
                kw, tradeSeq, true, lectures, includeCanceled)
                + saleRepository.countShippedConsign(from, to,
                MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                kw,
                consignOutOk(categories, shipmentTypes), MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                MultiSelect.isAny(normalizePairs(partnerSchools)),
                MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq)
                // ★반품 줄도 **총 건수에 더한다**. 빼먹으면 목록엔 나오는데 페이지 수가 모자라
                //   마지막 쪽의 반품이 통째로 안 보인다(SQL 페이징이라 화면에서 못 고친다).
                + saleRepository.countShippedConsignReturn(from, to,
                MultiSelect.isAny(partnerIds), MultiSelect.orPlaceholder(partnerIds, 0L),
                MultiSelect.isAny(schoolCodes), MultiSelect.orPlaceholder(schoolCodes, "\u0000"),
                MultiSelect.isAny(productIds), MultiSelect.orPlaceholder(productIds, 0L),
                MultiSelect.isAny(divisionCodes), MultiSelect.orPlaceholder(divisionCodes, "\u0000"),
                kw,
                consignRetOk(categories, shipmentTypes), MultiSelect.isAny(warehouseIds), MultiSelect.orPlaceholder(warehouseIds, 0L),
                MultiSelect.isAny(normalizePairs(partnerSchools)),
                MultiSelect.orPlaceholder(normalizePairs(partnerSchools), "\u0000"),
                MultiSelect.isAny(salesChannels), hasUnclassifiedChannel(salesChannels),
                MultiSelect.orPlaceholder(namedChannels(salesChannels), "\u0000"), tradeSeq);

        // 페이지 안의 id 만 모아 **한 번에** 읽는다(행마다 읽으면 N+1이다).
        List<Long> saleIds = new ArrayList<>();
        List<Long> consignIds = new ArrayList<>();
        List<Long> returnIds = new ArrayList<>();
        for (Object[] r : rows) {
            if ("C".equals(r[0])) {
                consignIds.add(((Number) r[1]).longValue());
            } else if ("R".equals(r[0])) {
                returnIds.add(((Number) r[1]).longValue());
            } else {
                saleIds.add(((Number) r[1]).longValue());
            }
        }
        Map<Long, Sale> saleById = new HashMap<>();
        saleRepository.findAllById(saleIds).forEach(x -> saleById.put(x.getId(), x));
        Map<Long, com.daesung.sales.consignment.entity.ConsignmentOut> coById = new HashMap<>();
        consignmentService.findAllByIds(consignIds).forEach(x -> coById.put(x.getId(), x));
        Map<Long, com.daesung.sales.consignment.entity.ConsignmentReturn> crById = new HashMap<>();
        consignmentReturnRepository.findAllById(returnIds).forEach(x -> crById.put(x.getId(), x));

        // union 이 준 **순서 그대로** 줄을 만든다(일자 내림차순).
        List<Sale> ordered = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            long id = ((Number) r[1]).longValue();
            if ("C".equals(r[0])) {
                var co = coById.get(id);
                if (co != null) {
                    ordered.add(viewOf(co));
                }
            } else if ("R".equals(r[0])) {
                var cr = crById.get(id);
                if (cr != null) {
                    ordered.add(returnViewOf(cr));
                }
            } else {
                Sale sale = saleById.get(id);
                if (sale != null) {
                    ordered.add(sale);
                }
            }
        }

        Map<String, SalesDivision> divisions = new HashMap<>();
        for (SalesDivision d : salesDivisionRepository.findAll()) {
            divisions.put(d.getCode(), d);
        }
        var schoolTypes = schoolTypesOf(ordered);
        var schoolNames = schoolNamesOf(ordered);
        var channels = salesChannelsOf(ordered);

        List<SaleResponse> content = new ArrayList<>(ordered.size());
        for (Sale sale : ordered) {
            content.add(toResponse(sale, divisions, schoolTypes, schoolNames, channels, couponCount));
        }
        return PageResponse.of(new org.springframework.data.domain.PageImpl<>(
                content, pageable, total));
    }

    /**
     * 위탁 미결 한 건을 <b>출고/반품 조회에 보일 모양</b>으로. 저장하지 않는다
     * ({@link Sale#forConsignmentView} 주석 참고).
     *
     * <p>수량은 <b>원출고</b>({@code originalQty})다 — 잔여를 쓰면 정산할수록 출고가 줄어든다(§4-4).
     */
    /**
     * 위탁 반품 이력 → 출고/반품 조회의 <b>반품 줄</b>(발주처 2026-12-01).
     *
     * <p>‼️<b>거래일자는 반품 처리일</b>이다. 원 출고일로 두면 발주처가 10월 줄을 보고
     * "12월에 반품했는데 왜 10월인가" 하게 된다 — 그래서 못박아 둔 요구다.
     */
    private Sale returnViewOf(com.daesung.sales.consignment.entity.ConsignmentReturn cr) {
        var co = cr.getConsignmentOut();
        Sale v = Sale.forConsignmentReturnView(cr.getReturnNo(), co.getSourceOutNo(),
                cr.getProcessedDate(), co.getPartner(), co.getProduct(),
                co.getUnitPrice(), co.getSupplyRate(), cr.getReturnQty(),
                co.getSchoolCode(), co.getSchoolName(),
                consignmentService.consignWarehouseOrNull(co));
        // 반품 줄도 원 위탁출고의 번호·거래순번을 보인다 — 어느 주문의 반품인지 짚을 수 있게.
        v.applyConsignViewKeys(co.getSourceOutNo(), consignTradeSeq(co));
        return v;
    }

    private Sale viewOf(com.daesung.sales.consignment.entity.ConsignmentOut co) {
        Sale v = Sale.forConsignmentView(co.getSourceOutNo(), co.getTradeDate(), co.getPartner(),
                co.getProduct(), co.getUnitPrice(), co.getSupplyRate(), co.getOriginalQty(),
                co.getSchoolCode(), co.getSchoolName(), consignmentService.consignWarehouseOrNull(co));
        // ★등록번호 칸 = 위탁출고번호, 거래순번 = 그 주문의 거래순번(PM 2026-12-08).
        //   위탁출고는 정산 전엔 매출 등록 건이 아니라 E- 등록번호가 없다 — 빈칸이면 발주처가 오류로 본다.
        v.applyConsignViewKeys(co.getSourceOutNo(), consignTradeSeq(co));
        return v;
    }

    /** 그 위탁출고가 만든 주문(발송 건)의 거래순번. 없으면 null. */
    private Integer consignTradeSeq(com.daesung.sales.consignment.entity.ConsignmentOut co) {
        return shipmentService.consignTradeSeq(co.getTradeDate(), co.getPartner().getId(),
                co.getSchoolCode(), co.getProduct().getSalesDivision());
    }

    /**
     * 위탁출고 줄('C')이 이 조건에 걸리나 — <b>화면에 보이는 값</b>으로 판정한다(2026-12-08).
     * 위탁출고 줄은 회계구분 <b>매출(SALE)</b> · 출고유형 <b>위탁출고(CONSIGN_SHIP)</b>로 보인다.
     */
    private static boolean consignOutOk(List<SalesCategory> categories, List<ShipmentType> shipmentTypes) {
        return (MultiSelect.isAny(categories) || categories.contains(SalesCategory.SALE))
                && (MultiSelect.isAny(shipmentTypes) || shipmentTypes.contains(ShipmentType.CONSIGN_SHIP));
    }

    /** 위탁반품 줄('R')이 걸리나 — 회계구분 <b>반품(RETURN)</b> · 출고유형 <b>반품(RETURN)</b>으로 보인다. */
    private static boolean consignRetOk(List<SalesCategory> categories, List<ShipmentType> shipmentTypes) {
        return (MultiSelect.isAny(categories) || categories.contains(SalesCategory.RETURN))
                && (MultiSelect.isAny(shipmentTypes) || shipmentTypes.contains(ShipmentType.RETURN));
    }


    /**
     * 매출 한 줄 → 응답. <b>두 경로(일반 조회·출고/반품 조회)가 같은 매핑을 쓴다</b> —
     * 복사해 두면 한쪽 칸만 채워져 화면이 조건에 따라 달라진다.
     */
    private SaleResponse toResponse(Sale s, Map<String, SalesDivision> divisions,
                                    Map<String, com.daesung.sales.school.entity.SchoolType> schoolTypes,
                                    Map<String, String> schoolNames,
                                    Map<String, String> channels, boolean couponCount) {
        return SaleResponse.from(
                s, divisions.get(s.getProduct().getSalesDivision()),
                // ‼️학교코드가 없는 매출이 흔하다(학교 없이 거래처로만 나가는 건).
                //   Map.of() 는 **null 키 조회에서 NPE**를 던진다 — 빈 맵이어도 그렇다.
                //   schoolAttr 가 그 검사를 먼저 한다(실제로 GET /sales 가 통째로 500이었다).
                // ★셋 다 **거래처 DSRE 코드 + 학교코드**로 고른다 — 같은 학교코드가
                //   지사마다 따로 있어 코드만 보면 남의 지사 행이 붙는다(schoolTypesOf 주석).
                schoolAttr(schoolTypes, s),
                // 학교명 보완(항목 13-③) · 쿠폰 카운트(항목 13-⑤)
                schoolAttr(schoolNames, s),
                // 판매채널도 학교 마스터 값이다(레거시 schDataDT.type1).
                schoolAttr(channels, s),
                couponCount);
    }

    /**
     * 거래처×학교 쌍을 쿼리가 비교할 모양으로 다듬는다.
     *
     * <p>화면은 {@code 12}(그 거래처 전체) 또는 {@code 12:S001}(그 학교만)로 보낸다.
     * 앞 형태를 {@code 12:*} 로 바꿔 두면 쿼리에서 한 번에 비교된다.
     *
     * <p>★<b>왜 이 축이 따로 필요한가</b> — 거래처목록 AND 학교목록으로는
     * "A는 전체, B는 그 학교만"을 표현할 수 없다. 학교목록을 걸면 A의 나머지 학교까지 빠진다.
     */
    private static List<String> normalizePairs(List<String> pairs) {
        if (MultiSelect.isAny(pairs)) {
            return pairs;
        }
        List<String> out = new ArrayList<>(pairs.size());
        for (String raw : pairs) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String v = raw.trim();
            out.add(v.contains(":") ? v : v + ":*");
        }
        return out;
    }

    /**
     * 페이지에 실린 학교코드의 <b>학교명</b>을 한 번에 가져온다(N+1 방지).
     * 매출에 이름이 이미 있으면 그대로 두고, 빈 것만 이 값으로 채운다 —
     * 등록 당시 이름과 지금 마스터 이름이 다를 수 있어 덮어쓰지 않는다.
     */
    private Map<String, String> schoolNamesOf(Iterable<Sale> page) {
        java.util.Set<String> codes = new java.util.HashSet<>();
        page.forEach(s -> {
            if (s.getSchoolCode() != null && !s.getSchoolCode().isBlank()
                    && (s.getSchoolName() == null || s.getSchoolName().isBlank())) {
                codes.add(s.getSchoolCode());
            }
        });
        if (codes.isEmpty()) {
            return Map.of();
        }
        // ‼️거래처까지 맞춰 고른다 — 같은 학교코드가 지사마다 따로 있다(schoolTypesOf 주석 참고).
        return schoolAttrOf(page, com.daesung.sales.school.entity.School::getSchoolName);
    }

    /** 페이지에 실린 학교코드의 <b>판매채널</b>을 한 번에 가져온다(N+1 방지). */
    private Map<String, String> salesChannelsOf(Iterable<Sale> page) {
        java.util.Set<String> codes = new java.util.HashSet<>();
        page.forEach(s -> {
            if (s.getSchoolCode() != null && !s.getSchoolCode().isBlank()) {
                codes.add(s.getSchoolCode());
            }
        });
        if (codes.isEmpty()) {
            return Map.of();
        }
        // ‼️거래처까지 맞춰 고른다 — 같은 학교코드가 지사마다 따로 있다(schoolTypesOf 주석 참고).
        return schoolAttrOf(page, sc -> {
            String ch = sc.getSalesChannel();
            return (ch == null || ch.isBlank()) ? null : ch;
        });
    }

    /**
     * 페이지에 실린 학교코드의 학교/학원 구분을 한 번에 가져온다(N+1 방지).
     *
     * <p>‼️<b>학교코드만으로 찾으면 안 된다</b>(프론트 전달 2026-11-13 §2).
     * 학교 마스터는 <b>(거래처 × 학교)</b> 단위라 <b>같은 학교코드가 지사마다 따로</b> 있고,
     * 그 행들의 구분이 갈린다. 운영 실측 — 같은 코드에 학교·학원이 함께 있는 코드가
     * <b>52개</b>이고 2026 매출 <b>192줄</b>이 거기 걸린다.
     * <pre>
     *   30081 수원학원  ·  cust_code 30002(미고북스)      → HAKWON
     *   30081 수원학원  ·  cust_code 30003(수원 미고북스) → SCHOOL
     * </pre>
     * 코드만 보면 먼저 읽힌 행이 이겨서, A14C122(DSRE 30002) 매출에 SCHOOL 이 붙었다
     * — 레거시는 「학원」이다.
     *
     * <p>★그래서 <b>거래처의 DSRE 코드 + 학교코드</b>로 고른다
     * ({@code schools.cust_code} 가 DSRE 코드다 — {@code A14C122 → 30002} 실측).
     * 거래처로 못 고르면(매핑 없음) 종전처럼 학교코드만으로 찾는다 — 그 편이 비는 것보다 낫다.
     */
    private Map<String, com.daesung.sales.school.entity.SchoolType> schoolTypesOf(Iterable<Sale> page) {
        return schoolAttrOf(page, com.daesung.sales.school.entity.School::getSchoolType);
    }

    /**
     * 학교 마스터에서 값 하나를 <b>거래처까지 맞춰</b> 뽑는 공통 경로.
     * 키는 {@code "<DSRE코드>|<학교코드>"} 와 {@code "|<학교코드>"}(거래처 못 찾은 경우) 두 가지로 담는다.
     *
     * <p>★{@link #schoolTypesOf}·{@link #schoolNamesOf}·{@link #salesChannelsOf} 가 같은 규칙을
     * 쓰도록 한 곳에 둔다 — 셋이 따로 찾으면 한 화면에서 구분·이름·채널이 서로 다른 행을 가리킬 수 있다.
     */
    private <T> Map<String, T> schoolAttrOf(
            Iterable<Sale> page,
            java.util.function.Function<com.daesung.sales.school.entity.School, T> getter) {
        java.util.Set<String> codes = new java.util.HashSet<>();
        page.forEach(s -> {
            if (s.getSchoolCode() != null && !s.getSchoolCode().isBlank()) {
                codes.add(s.getSchoolCode());
            }
        });
        if (codes.isEmpty()) {
            return Map.of();
        }
        Map<String, T> out = new HashMap<>();
        for (com.daesung.sales.school.entity.School sc : schoolRepository.findBySchoolCodeIn(codes)) {
            T v = getter.apply(sc);
            if (v == null) {
                continue;
            }
            String cust = (sc.getCustCode() == null) ? "" : sc.getCustCode();
            out.put(cust + "|" + sc.getSchoolCode(), v);
            // 거래처를 못 맞추는 매출을 위한 보루 — 먼저 읽힌 행을 쓴다(종전 동작).
            out.putIfAbsent("|" + sc.getSchoolCode(), v);
        }
        return out;
    }

    /**
     * 매출 한 줄이 가리키는 학교 속성을 꺼낸다 — <b>거래처 DSRE 코드로 먼저</b>, 없으면 학교코드만으로.
     * {@link #schoolAttrOf} 가 담은 두 가지 키를 그 순서로 본다.
     */
    private static <T> T schoolAttr(Map<String, T> map, Sale s) {
        String code = s.getSchoolCode();
        if (code == null || code.isBlank() || map.isEmpty()) {
            return null;
        }
        String dsre = (s.getPartner() == null) ? null : s.getPartner().getDsreCode();
        if (dsre != null && !dsre.isBlank()) {
            T hit = map.get(dsre + "|" + code);
            if (hit != null) {
                return hit;
            }
        }
        return map.get("|" + code);
    }

    /** 단건 응답용 세부구분 조회. 미지정이면 null → 대분류가 '미분류'로 나간다. */
    private SalesDivision divisionOf(Sale sale) {
        String code = sale.getProduct().getSalesDivision();
        return (code == null || code.isBlank())
                ? null : salesDivisionRepository.findByCode(code).orElse(null);
    }


    // ─────────────────────────────────────────────────────────────────────
    // 물류 계정의 반품 줄 고치기 (발주처 2026-12-01)
    // ─────────────────────────────────────────────────────────────────────

    /**
     * 반품 줄인지 · 본인이 등록한 줄인지 확인한다.
     *
     * <p>‼️<b>물류 계정이 자기가 등록한 반품을 고칠 수 없었다.</b>
     * 반품 등록은 `/sales/return-inbound`(물류 쓰기 허용)인데 수정·삭제·취소는
     * `/sales/**`(=통합 매출 조회와 같은 칸, 물류 닫힘)로 떨어져
     * 「반품은 매출이라 매출 편집 권한이 있어야 한다」로 막혔다(발주처 시험 2026-12-01).
     *
     * <p>그래서 <b>반품 전용 경로</b>를 따로 두고, 그 경로에 이 검사를 건다 —
     * 경로를 가르는 것만으로는 <b>물류가 남의 매출까지</b> 고칠 수 있게 된다.
     *
     * <ul>
     *   <li><b>반품 줄만</b> — 출고유형이 RETURN 이 아니면 거부. 일반 매출을 이 경로로 못 고친다.</li>
     *   <li><b>본인이 등록한 줄만</b> — `created_by` 가 지금 로그인 사용자여야 한다
     *       (발주처: 「본인이 등록한 반품 줄에 한해」).</li>
     *   <li><b>관리자는 예외</b> — 담당자가 퇴사·부재일 때 손댈 길이 없으면 안 된다.</li>
     * </ul>
     *
     * <p>마감·발송상태·위탁정산 검사는 <b>기존 경로와 똑같이</b> 그대로 걸린다 —
     * 여기서 다시 구현하지 않는다(규칙이 두 곳으로 갈리면 경로마다 결과가 달라진다).
     */
    private void assertOwnReturnLine(Sale sale) {
        if (sale.getShipmentType() != com.daesung.sales.salestype.entity.ShipmentType.RETURN) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "이 경로로는 반품 줄만 고칠 수 있습니다. 반품이 아닌 매출은 [통합 매출 조회]에서 처리하세요.");
        }
        if (currentAuditor.hasRole("ADMIN")) {
            return;
        }
        String me = currentAuditor.username();
        String owner = sale.getCreatedBy();
        if (owner == null || !owner.equals(me)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "본인이 등록한 반품만 고칠 수 있습니다. 이 줄의 등록자는 "
                            + (owner == null ? "알 수 없음" : owner) + " 입니다.");
        }
    }

    private Sale requireSale(Long id) {
        return saleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "매출을 찾을 수 없습니다."));
    }

    /** [물류] 본인이 등록한 반품 줄 수정 — 검사만 더하고 {@link #update}를 그대로 쓴다. */
    @Transactional
    public SaleResponse updateOwnReturn(Long id, com.daesung.sales.sale.dto.SaleUpdateRequest req) {
        assertOwnReturnLine(requireSale(id));
        return update(id, req);
    }

    /** [물류] 본인이 등록한 반품 줄 삭제 — 검사만 더하고 {@link #deleteWithWarnings}를 그대로 쓴다. */
    @Transactional
    public List<com.daesung.sales.inventory.dto.StockWarning> deleteOwnReturnWithWarnings(
            Long id, String reason) {
        assertOwnReturnLine(requireSale(id));
        return deleteWithWarnings(id, reason);
    }

    /** [물류] 본인이 등록한 반품 줄 취소 — 검사만 더하고 {@link #cancel}을 그대로 쓴다. */
    @Transactional
    public SaleResponse cancelOwnReturn(Long id, String reason, LocalDate cancelDate) {
        assertOwnReturnLine(requireSale(id));
        return cancel(id, reason, cancelDate);
    }
}