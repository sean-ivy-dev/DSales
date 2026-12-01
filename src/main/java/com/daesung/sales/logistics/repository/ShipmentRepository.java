package com.daesung.sales.logistics.repository;

import com.daesung.sales.logistics.entity.DeliveryType;
import com.daesung.sales.logistics.entity.Shipment;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShipmentRepository extends JpaRepository<Shipment, Long> {

    /**
     * 그 <b>신청번호(DSRE reqCd)</b>로 세운 매출이 묶인 발송 건들.
     *
     * <p>근거: 프론트 실측 지적(2026-10-01, 2026-10-08 [A]5) — 「발송취소가 실제로 상태를
     * 되돌리지 못한다」. 원인은 <b>축이 둘</b>이었다. 발송취소는 DSRE {@code STATE} 를 D→W 로
     * 되돌리는데, 작업요청서 화면의 '발송완료'는 <b>우리 {@code shipment.sent_date}</b> 로
     * 판정한다 — DSRE 는 돌아갔는데 우리 화면은 계속 발송완료로 보였다.
     *
     * <p>발송 건은 (거래일자·거래처·학교·분류)로 묶이므로, 신청번호에서 그 키를 거쳐 되짚는다.
     * ★취소된 매출은 제외한다 — 되돌린 건의 신청번호로 남의 발송 건을 내리면 안 된다.
     */
    @Query("""
            select distinct sh from Shipment sh
             where exists (select 1 from Sale sa join sa.product p
                            where sa.reqCd = :reqCd and sa.canceled = false and sa.canceledByNo is null
                              and sa.salesDate = sh.tradeDate
                              and sa.partner.id = sh.partner.id
                              and coalesce(sa.schoolCode, '') = coalesce(sh.schoolCode, '')
                              and coalesce(p.salesDivision, '') = coalesce(sh.tradeClass, ''))
            """)
    List<Shipment> findByReqCd(@Param("reqCd") Integer reqCd);

    /**
     * 발송 건에 묶인 신청번호들 — {@link #findByReqCd}의 역방향(작업요청서 {@code reqCds} 와 같은 기준).
     * 취소된 매출은 뺀다.
     *
     * <p>★<b>연결은 직접 외래키가 아니라 4칸 복합키다</b>(거래일자·거래처·학교코드·거래분류).
     * {@code shipment} 에는 {@code req_cd} 컬럼이 없고, {@code sales.req_cd} 를 경유한다.
     * 그래서 결과가 <b>단건이 아니라 목록</b>이다 — 같은 날 같은 거래처·학교·분류로 두 신청이
     * 들어오면 둘 다 붙는다.
     *
     * <p>‼️<b>{@code sales.req_cd} 는 DSRE 신청을 거친 매출만 갖는다.</b>
     * {@code Sale.linkOrder} 호출부가 셋뿐이다 — 매출일괄등록 · 더프 일괄등록 ·
     * DSRE 신규 주문 등록. 수기 매출등록 · 엑셀 업로드 · 반품입고 · 위탁정산 ·
     * <b>특약점 새 주문</b>은 전부 {@code NULL} 이다.
     *
     * <p>★<b>그래서 {@code shipment} 에 {@code req_cd} 를 추가하지 않는다</b>(10/26 §10-2 숙제의 답).
     * 10/27 명세 §1 이 "송장·거래명세서 표시(§4·§5)는 <b>새 탭 주문에 적용</b>한다,
     * 기존 모의고사 탭에는 적용하지 않는다"로 적용 대상을 바꿨고, 새 탭 주문은
     * "<b>매출 주문으로 저장</b>"이라 {@code tbl_request_info} 에 들어가지 않는다 —
     * 담을 값이 없다. 사이트용 송장·거래명세서는 <b>거래처(서버 세션)+기간</b>으로
     * 우리 주문({@code entry_no})을 직접 읽는다.
     * 조사 상세: {@code docs-local/1028-docs/조사_REQCD-SHIPMENT_연결경로.md}.
     */
    @Query("""
            select distinct sa.reqCd from Sale sa join sa.product p, Shipment sh
             where sh.id = :shipmentId
               and sa.reqCd is not null and sa.canceled = false and sa.canceledByNo is null
               and sa.salesDate = sh.tradeDate
               and sa.partner.id = sh.partner.id
               and coalesce(sa.schoolCode, '') = coalesce(sh.schoolCode, '')
               and coalesce(p.salesDivision, '') = coalesce(sh.tradeClass, '')
             order by sa.reqCd
            """)
    List<Integer> findReqCds(@Param("shipmentId") Long shipmentId);

    /**
     * 여러 발송 건의 신청번호를 <b>한 번에</b>. 반환 {@code Object[]}: [shipmentId, reqCd].
     *
     * <p>★목록 화면이 쓴다. {@link #findReqCds} 를 행마다 부르면 N+1 이고,
     * 그 뒤에 DSRE 왕복까지 붙으면 한 페이지에 수십 번이 된다.
     */
    @Query("""
            select distinct sh.id, sa.reqCd from Sale sa join sa.product p, Shipment sh
             where sh.id in :shipmentIds
               and sa.reqCd is not null and sa.canceled = false and sa.canceledByNo is null
               and sa.salesDate = sh.tradeDate
               and sa.partner.id = sh.partner.id
               and coalesce(sa.schoolCode, '') = coalesce(sh.schoolCode, '')
               and coalesce(p.salesDivision, '') = coalesce(sh.tradeClass, '')
            """)
    List<Object[]> findReqCdsOf(@Param("shipmentIds") java.util.Collection<Long> shipmentIds);

    /** 한 주문(등록 묶음)이 만든 발송 건들. 주문 수정 뒤 빈 것을 걷을 때 쓴다. */
    @Query("select s from Shipment s where s.entryNo = :entryNo")
    List<Shipment> findByEntryNo(@Param("entryNo") String entryNo);

    /**
     * 발송 묶음 키 — (일자·거래처·학교·분류·<b>주문</b>).
     *
     * <p>★{@code entryNo}(주문 식별자 = 매출등록번호)가 키에 들어간다. 10/27 명세 §8-2
     * "출고 등록을 하면 <b>주문 단위</b>로 작업요청서에 보이게 한다" — 즉
     * <b>등록이 다르면 작업요청서도 갈려야</b> 한다. 예전엔 이 값이 없어 같은 날 같은
     * 학교로 다섯 번 주문해도 한 건에 합쳐졌고, 거래순번도 1개뿐이었다(프론트 B-2② 지적).
     *
     * <p>{@code entryNo} 가 null 이면 예전처럼 (일자·거래처·학교·분류)로만 묶인다 —
     * 위탁출고가 그 경우다(출고번호가 품목마다 생겨 주문 식별자로 못 쓴다).
     */
    @Query("""
            select s from Shipment s
             where s.tradeDate = :tradeDate and s.partner.id = :partnerId
               and ((:schoolCode is null and s.schoolCode is null) or s.schoolCode = :schoolCode)
               and ((:tradeClass is null and s.tradeClass is null) or s.tradeClass = :tradeClass)
               and ((:entryNo is null and s.entryNo is null) or s.entryNo = :entryNo)
            """)
    Optional<Shipment> findKey(@Param("tradeDate") LocalDate tradeDate,
                               @Param("partnerId") Long partnerId,
                               @Param("schoolCode") String schoolCode,
                               @Param("tradeClass") String tradeClass,
                               @Param("entryNo") String entryNo);

    /**
     * <b>빈 작업요청서를 걷어낼 때</b> 쓰는 조회 — {@link #findKey} 보다 넓게 본다.
     *
     * <p>‼️{@code findKey} 는 {@code entryNo} 가 <b>정확히 일치</b>해야 찾는데,
     * <b>살아 있는 발송 34,517건 중 34,515건이 {@code entryNo} 가 비어 있다</b>
     * (2026-11-13 운영 실측 — 이관분이 그렇게 들어왔다).
     * 매출에는 등록번호가 있으니 짝이 안 맞아, <b>매출을 지워도 발송을 못 찾고 그대로 남았다</b>
     * — A10A103 #97598 이 그 사례이고, 같은 모양이 2건 더 있었다(A30D201 10/27 D모의고사).
     *
     * <p>그래서 삭제 경로에서는 <b>등록번호가 같은 것 ∪ 등록번호가 비어 있는 것</b>을 본다.
     * ★<b>{@code findKey}(묶는 키)는 건드리지 않는다</b> — 거기서 {@code entryNo} 를 빼면
     * "같은 날 같은 학교로 다섯 번 주문해도 작업요청서가 한 건"이던 문제가 되살아난다
     * (프론트 B-2② 지적으로 넣은 조건이다).
     *
     * <p>★이미 삭제된 것은 제외한다 — 호출부가 다시 지우려 들 이유가 없다.
     */
    @Query("""
            select s from Shipment s
             where s.tradeDate = :tradeDate and s.partner.id = :partnerId
               and ((:schoolCode is null and s.schoolCode is null) or s.schoolCode = :schoolCode)
               and ((:tradeClass is null and s.tradeClass is null) or s.tradeClass = :tradeClass)
               and (s.entryNo is null or s.entryNo = :entryNo)
               and s.deletedAt is null
            """)
    List<Shipment> findForCleanup(@Param("tradeDate") LocalDate tradeDate,
                                  @Param("partnerId") Long partnerId,
                                  @Param("schoolCode") String schoolCode,
                                  @Param("tradeClass") String tradeClass,
                                  @Param("entryNo") String entryNo);

    /**
     * 기간·조건 조회. printed: true=출력분만, false=미출력분만, null=전체
     * (레거시 작업요청서의 '출력 안 된 건만' 필터에 대응).
     * acknowledged 도 같은 규칙이다 — 확인은 출력 다음 단계라 "출력됐는데 아직 확인 안 된 건"을
     * {@code printed=true &amp; acknowledged=false} 로 추릴 수 있어야 한다.
     */
    @Query("""
            select s from Shipment s join fetch s.partner p
             where s.tradeDate between :from and :to
               and (:tradeClass is null or s.tradeClass = :tradeClass)
               and (:partnerId is null or p.id = :partnerId)
               and (:printed is null
                    or (:printed = true  and s.printedAt is not null)
                    or (:printed = false and s.printedAt is null))
               and (:acknowledged is null
                    or (:acknowledged = true  and s.acknowledgedAt is not null)
                    or (:acknowledged = false and s.acknowledgedAt is null))
               and (:deliveryType is null or s.deliveryType = :deliveryType)
             order by s.tradeDate desc, p.code, s.schoolCode
            """)
    List<Shipment> search(@Param("from") LocalDate from, @Param("to") LocalDate to,
                          @Param("tradeClass") String tradeClass,
                          @Param("partnerId") Long partnerId,
                          @Param("printed") Boolean printed,
                          @Param("acknowledged") Boolean acknowledged,
                          @Param("deliveryType") DeliveryType deliveryType);

    /**
     * 미확인(미출력) 발송 건수. 대시보드 '미확인 출고요청' 카드와 메뉴 배지가 쓴다.
     *
     * <p>판정은 {@link #search} 의 {@code printed=false} 와 <b>같다</b>(printedAt is null).
     * 따로 세면 카드에는 3건인데 화면을 열면 5건인 상황이 생긴다.
     */
    /**
     * ‼️<b>묶음 단위로 센다</b>(2026-11-17) — 형제 발송을 각각 세면 배지가 부풀었다.
     * 이관이 한 묶음을 발송 16~43건으로 쪼개 넣은 곳이 있고, 화면에는 **대표 한 줄만**
     * 보이는데 배지가 16을 세면 담당자가 처리할 수 없는 숫자를 본다(프론트 지적 §1-①).
     * 출력도 이제 묶음 전체에 걸리므로({@code ShipmentService.markPrinted})
     * 묶음은 전부 출력되거나 전부 미출력이다 — 묶음 단위가 맞는 셈이다.
     */
    @Query("""
            select count(distinct coalesce(s.entryNo,
                     concat(s.tradeDate, '|', s.partner.id, '|',
                            coalesce(s.schoolCode, ''), '|', coalesce(s.tradeClass, ''))))
              from Shipment s
             where s.tradeDate between :from and :to
               and s.printedAt is null
            """)
    int countUnprinted(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 작업요청서 조회 — <b>삭제된 건까지</b>(9/27 회의 항목 20 ②).
     *
     * <p>★{@code @SQLRestriction} 때문에 JPQL 로는 삭제분을 볼 수 없다. 네이티브로 우회한다.
     *
     * <p>★<b>왜 삭제분을 보여줘야 하는가</b> — 레거시가 그렇게 한다.
     * 목록에서 지우지 않고 <b>취소선+회색</b>으로 남긴다({@code 작업요청서.vb:768}).
     * 숨겨 버리면 "취소된 건"과 "원래 없던 건"이 구분되지 않아, 담당자가 같은 발송을 다시 만든다.
     * 대신 출력·확인·발송 대상에서는 빠진다(레거시 377·890·1016행도 {@code Continue For}).
     */
    @Query(value = """
            SELECT s.* FROM shipment s
              JOIN partners p ON p.id = s.partner_id
             WHERE s.trade_date BETWEEN :from AND :to
               AND (:tradeClass IS NULL OR s.trade_class = :tradeClass)
               AND (CAST(:partnerId AS SIGNED) IS NULL OR p.id = :partnerId)
               AND (CAST(:printed AS SIGNED) IS NULL
                    OR (:printed = 1 AND s.printed_at IS NOT NULL)
                    OR (:printed = 0 AND s.printed_at IS NULL))
               AND (CAST(:acknowledged AS SIGNED) IS NULL
                    OR (:acknowledged = 1 AND s.acknowledged_at IS NOT NULL)
                    OR (:acknowledged = 0 AND s.acknowledged_at IS NULL))
               AND (:deliveryType IS NULL OR s.delivery_type = :deliveryType)
            """ + NOT_INTAKE + """
             ORDER BY s.trade_date DESC, p.code, s.school_code
            """, nativeQuery = true)
    List<Shipment> findAllIncludingDeleted(@Param("from") LocalDate from,
                                           @Param("to") LocalDate to,
                                           @Param("tradeClass") String tradeClass,
                                           @Param("partnerId") Long partnerId,
                                           @Param("printed") Integer printed,
                                           @Param("acknowledged") Integer acknowledged,
                                           @Param("deliveryType") String deliveryType,
                                           @Param("excludeIntake") Integer excludeIntake);

    /**
     * 위와 같은 조건의 <b>페이지</b>. 작업요청서 목록이 쓴다.
     *
     * <p>‼️<b>왜 페이징이 필요한가</b> — 이관 뒤 발송이 48,755건이 되자 넓은 기간(2020~2035)
     * 조회가 <b>17,866건 / 응답 11.6MB / 27.6초</b>가 됐고, 배포 서버(힙 478MB)에서
     * <b>OutOfMemoryError 로 앱이 죽었다</b>(2026-10-19 실측).
     * 화면이 기간을 비우면 그 넓은 기간으로 부른다.
     *
     * <p>★전량을 못 읽게 막는 것이 요점이다. 줄(도서 목록)은 <b>이 페이지의 발송 건</b>에
     * 대해서만 모으므로, 페이지가 작으면 줄 조회 범위도 같이 줄어든다.
     */
    @Query(value = """
            SELECT s.* FROM shipment s
              JOIN partners p ON p.id = s.partner_id
             WHERE s.trade_date BETWEEN :from AND :to
               AND (:tradeClass IS NULL OR s.trade_class = :tradeClass)
               AND (CAST(:partnerId AS SIGNED) IS NULL OR p.id = :partnerId)
               AND (CAST(:printed AS SIGNED) IS NULL
                    OR (:printed = 1 AND s.printed_at IS NOT NULL)
                    OR (:printed = 0 AND s.printed_at IS NULL))
               AND (CAST(:acknowledged AS SIGNED) IS NULL
                    OR (:acknowledged = 1 AND s.acknowledged_at IS NOT NULL)
                    OR (:acknowledged = 0 AND s.acknowledged_at IS NULL))
               AND (:deliveryType IS NULL OR s.delivery_type = :deliveryType)
            """ + NOT_INTAKE + """
             ORDER BY s.trade_date DESC, p.code, s.school_code, s.id
            """,
            countQuery = """
            SELECT COUNT(*) FROM shipment s
              JOIN partners p ON p.id = s.partner_id
             WHERE s.trade_date BETWEEN :from AND :to
               AND (:tradeClass IS NULL OR s.trade_class = :tradeClass)
               AND (CAST(:partnerId AS SIGNED) IS NULL OR p.id = :partnerId)
               AND (CAST(:printed AS SIGNED) IS NULL
                    OR (:printed = 1 AND s.printed_at IS NOT NULL)
                    OR (:printed = 0 AND s.printed_at IS NULL))
               AND (CAST(:acknowledged AS SIGNED) IS NULL
                    OR (:acknowledged = 1 AND s.acknowledged_at IS NOT NULL)
                    OR (:acknowledged = 0 AND s.acknowledged_at IS NULL))
               AND (:deliveryType IS NULL OR s.delivery_type = :deliveryType)
            """ + NOT_INTAKE, nativeQuery = true)
    org.springframework.data.domain.Page<Shipment> findPageIncludingDeleted(
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("tradeClass") String tradeClass,
            @Param("partnerId") Long partnerId,
            @Param("printed") Integer printed,
            @Param("acknowledged") Integer acknowledged,
            @Param("deliveryType") String deliveryType,
            @Param("excludeIntake") Integer excludeIntake,
            org.springframework.data.domain.Pageable pageable);

    /**
     * <b>형제 발송</b> — 등록번호가 없고 (거래일·거래처·학교·분류)가 그 발송과 같은 건들.
     * <b>자기 자신을 포함</b>한다.
     *
     * <h3>왜 필요한가(2026-11-17, 프론트 지적)</h3>
     * 이관이 한 묶음을 발송 여럿으로 쪼개 넣었고, 줄은 <b>대표 1건에만</b> 붙인다.
     * 그런데 작업요청서의 출력·발송완료·확인은 <b>발송 1건 단위</b>라,
     * 물류가 대표만 발송완료로 넘기면 <b>형제는 발송준비중에 남는다.</b>
     * 주문조회는 「가장 덜 진행된 발송」을 보여주므로 그 주문이 계속 발송준비중으로 보인다.
     * → 상태 처리는 <b>묶음 전체에</b> 걸어야 한다.
     *
     * <p>★<b>등록번호가 있는 발송은 형제가 없다</b> — 자기 하나만 돌아온다.
     * 정상 등록분은 묶음이 쪼개지지 않으므로 종전과 같이 동작한다.
     *
     * <p>삭제된 건은 제외한다 — 이미 걷힌 지시를 함께 움직일 이유가 없다.
     */
    @Query("""
            select s from Shipment s
             where s.tradeDate = (select x.tradeDate from Shipment x where x.id = :id)
               and s.partner.id = (select x.partner.id from Shipment x where x.id = :id)
               and ((select x.schoolCode from Shipment x where x.id = :id) is null
                     and s.schoolCode is null
                    or s.schoolCode = (select x.schoolCode from Shipment x where x.id = :id))
               and ((select x.tradeClass from Shipment x where x.id = :id) is null
                     and s.tradeClass is null
                    or s.tradeClass = (select x.tradeClass from Shipment x where x.id = :id))
               and (s.entryNo is null or s.entryNo = '')
               and s.deletedAt is null
            """)
    List<Shipment> findSiblings(@Param("id") Long id);

    /** 삭제된 건 포함 단건 조회 — 삭제 대상을 찾을 때 쓴다(@SQLRestriction 우회). */
    @Query(value = "SELECT * FROM shipment WHERE id = :id", nativeQuery = true)
    Optional<Shipment> findByIdIncludingDeleted(@Param("id") Long id);

    /**
     * 진행상태 <b>랭크</b> 식(SQL). {@code OrderProgress.rankOf} 와 <b>같은 값</b>을 내야 한다.
     *
     * <p>★{@link com.daesung.sales.logistics.entity.Shipment#progressState()} 의 판정 순서를
     * 그대로 옮긴 것이다 — 삭제 &gt; 발송 &gt; 출력 &gt; 접수단계 &gt; 상품준비중.
     * 주문 목록을 <b>DB에서 걸러 페이징</b>하려면 상태를 SQL 로 알아야 해서 한 번 더 적는다.
     * ‼️어긋나면 "상태로 걸렀는데 다른 상태가 나온다"가 된다 — 테스트가 전 상태를 맞춰 본다.
     */
    String ORDER_STATE_RANK = """
            CASE WHEN s.deleted_at IS NOT NULL      THEN 99
                 WHEN s.sent_date  IS NOT NULL      THEN 5
                 WHEN s.printed_at IS NOT NULL      THEN 4
                 WHEN s.intake_state = 'CANCELED'      THEN 99
                 WHEN s.intake_state = 'SHIPPED'       THEN 5
                 WHEN s.intake_state = 'READY_TO_SHIP' THEN 4
                 WHEN s.intake_state = 'PREPARING'     THEN 3
                 WHEN s.intake_state = 'INSPECTING'    THEN 2
                 ELSE 1 END
            """;

    /**
     * 작업요청서에서 <b>접수 단계 건을 뺄 때</b> 쓰는 조건 — <b>랭크 3(상품준비중) 이상</b>만 남긴다.
     *
     * <p>근거: 발주처 회신 2026-11-16 — "작업요청서에는 <b>상품준비중부터</b> 올라오게.
     * 접수완료로 되돌린 주문은 목록에서 빠지게." 물류가 아직 넘겨받지 않은 주문을
     * 작업 지시로 보면 안 된다는 뜻이다.
     *
     * <p>‼️<b>정정(2026-11-16, PM 전달 2차)</b>: 처음에는 <b>접수완료(랭크 1)만</b> 뺐다.
     * 그런데 확정 내용은 "작업요청서는 상품준비중부터"라서 <b>상품검수(랭크 2)도 빠져야</b> 한다
     * — 상품검수는 아직 접수 단계이고 물류가 넘겨받은 상태가 아니다.
     * (운영에 상품검수 건이 0건이라 숫자는 바뀌지 않지만, 규칙이 어긋난 채로 두면
     * 그 상태를 처음 쓰는 날 조용히 틀린 목록이 나간다.)
     *
     * <p>‼️<b>SQL 로 걸러야 한다.</b> 작업요청서 목록은 DB 에서 페이징하므로
     * Java 에서 걸러내면 <b>총 건수·페이지 수가 틀어진다</b>(페이지마다 걸러진 수가 달라
     * 마지막 페이지가 비거나 건수가 안 맞는다).
     *
     * <p>★{@code :excludeIntake} 가 1 일 때만 적용한다 — 주문조회(§2-1)는
     * <b>접수 단계를 보여줘야 하는 화면</b>이다(거기서 고친다). 같은 조회를 두 화면이 쓴다.
     */
    String NOT_INTAKE = " AND (CAST(:excludeIntake AS SIGNED) IS NULL"
            + " OR :excludeIntake = 0 OR (" + ORDER_STATE_RANK + ") >= 3) ";

    /**
     * 주문 식별 키 식(SQL). {@code OrderProgress.orderKey} 와 <b>같아야 한다.</b>
     *
     * <h3>‼️정정(2026-11-17) — 등록번호 없는 발송은 <b>네 칸 키</b>로 묶는다</h3>
     * 예전엔 {@code CONCAT('#', s.id)} 로 <b>발송 건마다 다른 키</b>였다. 그런데
     * <b>이관이 한 묶음을 발송 여럿으로 쪼개 넣었다</b> — 10/31 자사몰은 (학교 89001 ·
     * 기타고사)가 전부 같은 발송 <b>16건</b>이고 거래순번만 1~16 인데, 그 날 매출 198줄은
     * 거래순번이 <b>전부 1</b>이라 줄을 발송별로 가를 축이 없다.
     * → 주문조회가 발송마다 198줄을 전부 붙여 <b>같은 값이 16번 더해졌다</b>
     * (실제 4.66억이 17.3억으로 보였다. 프론트 지적 2026-11-17 §1).
     *
     * <p>★그래서 <b>(거래일 · 거래처 · 학교 · 분류)</b> 네 칸이 모두 같고 등록번호가 없는
     * 발송은 <b>한 주문으로 본다</b>. 이관이 쪼갠 것을 되묶는 것이고,
     * 「한 주문이 발송 여럿으로 갈려도 한 줄」(§3-6)이라는 원래 규칙에 맞는다.
     *
     * <p>‼️<b>예전 주석의 우려는 네 칸 키로 해소된다.</b> 그 주석은 "(거래처·거래일자·
     * <b>거래순번</b>)으로 묶으면 무관한 옛 주문이 합쳐진다"였는데, 거래순번은 옛 행이
     * 기본값에 멈춰 있어 그랬다. 여기는 거래순번을 쓰지 않고 <b>학교·분류</b>를 쓴다 —
     * 네 칸이 모두 같은 건들은 원래 한 묶음이다.
     *
     * <p>‼️줄은 그 묶음에 <b>한 번만</b> 붙어야 한다({@code WorkService.buildWorkOrders} 의
     * 대표 발송 규칙). 키만 합치고 줄 부착을 그대로 두면 <b>합친 줄에서 16번 더해진다.</b>
     */
    /**
     * 묶음(주문)의 상태 랭크 — {@code OrderProgress.groupState} 와 <b>같은 규칙</b>이어야 한다.
     *
     * <h3>‼️갈라져서 실제로 틀렸다(2026-11-18)</h3>
     * {@code 58cbee9} 로 Java 쪽만 「이관 묶음은 대표 상태」로 바꾸고 <b>이 식을 안 바꿨다.</b>
     * 그래서 {@code state=RECEIVED} 로 걸렀는데 <b>발송준비중 행이 섞여 나왔다</b>
     * (운영 #97599 — 표시는 발송준비중, 필터는 접수완료로 집었다).
     * 건수도 52로 남아 보고 숫자(51)와 어긋났다.
     *
     * <h3>규칙</h3>
     * <pre>
     *   등록번호 있는 묶음   MIN(랭크)  — 갈린 발송이 각자 내용을 가진다(가장 덜 진행된 것)
     *   등록번호 없는 묶음   대표의 랭크 — 이관이 쪼갠 것이고 형제는 줄이 0이다
     * </pre>
     * 대표 = <b>살아 있는 것 중 가장 작은 id</b>. {@code GROUP_CONCAT} 을 (삭제여부, id) 로
     * 정렬해 <b>첫 값</b>을 꺼낸다 — 그게 대표의 랭크다.
     *
     * <p>★묶음이 1건이면 두 규칙의 결과가 같다(MIN = 대표). 전부 삭제된 묶음도 같다(99).
     */
    String GROUP_STATE_RANK =
            " CASE WHEN MAX(CASE WHEN s.entry_no IS NULL OR s.entry_no = '' THEN 0 ELSE 1 END) = 1"
            + "      THEN MIN(" + ORDER_STATE_RANK + ")"
            + "      ELSE CAST(SUBSTRING_INDEX(GROUP_CONCAT("
            + "               (" + ORDER_STATE_RANK + ")"
            + "               ORDER BY (s.deleted_at IS NOT NULL), s.id), ',', 1) AS SIGNED)"
            + " END ";

    String ORDER_KEY = "COALESCE(s.entry_no, CONCAT(s.trade_date, '|', s.partner_id, '|',"
            + " COALESCE(s.school_code, ''), '|', COALESCE(s.trade_class, '')))";

    /**
     * 주문조회(§2-1) <b>주문 단위</b> 키 페이지.
     *
     * <p>근거: 10/27 명세 §1 — "조회 대상을 <b>새 특약점 주문 + 매출에서 수기 등록한 주문</b>으로
     * 바꾼다. DSRE에서 운영하는 상품을 끌어오는 구조가 아니다." · §2-1 "수기 주문과
     * 온라인(특약점) 주문을 <b>함께</b> 보여준다".
     *
     * <p>★<b>왜 키만 먼저 뽑나.</b> 주문 하나가 발송 여러 건으로 갈릴 수 있어(§3-6)
     * 발송 단위로 페이징하면 같은 주문이 두 줄로 나오고 페이지 경계에서 쪼개진다.
     * 키로 페이징하고 그 키들의 발송을 모아 한 줄로 만든다.
     *
     * <p>‼️<b>삭제된 발송도 읽는다</b>({@code @SQLRestriction} 우회 네이티브) — 레거시처럼
     * 삭제 주문도 목록에 남기고 표시만 한다. 숨기면 담당자가 같은 주문을 다시 넣는다.
     */
    @Query(value = "SELECT " + ORDER_KEY + " AS okey"
            + " FROM shipment s JOIN partners p ON p.id = s.partner_id"
            + " WHERE s.trade_date BETWEEN :from AND :to"
            + "   AND (CAST(:partnerId AS SIGNED) IS NULL OR p.id = :partnerId)"
            + "   AND (:partnerCode IS NULL OR p.code = :partnerCode)"
            + "   AND (:keyword IS NULL OR LOWER(p.name) LIKE :keyword"
            + "        OR LOWER(COALESCE(s.school_name,'')) LIKE :keyword"
            + "        OR LOWER(COALESCE(s.entry_no,'')) LIKE :keyword)"
            // ★접수경로(프론트 I-2). 경로는 **매출** 에 있고 이 쿼리는 발송 건을 센다 —
            //   등록번호로 매출을 되짚는다. 'MANUAL' 은 **값이 비어 있는 옛 주문까지** 포함한다
            //   (특약점 연동이 2026-11 에 열렸으므로 그 전 주문은 전부 수기다).
            + "   AND (:channel IS NULL"
            + "        OR (:channel = 'MANUAL' AND NOT EXISTS ("
            + "              SELECT 1 FROM sales sx WHERE sx.entry_no = s.entry_no"
            + "                AND sx.channel = 'ONLINE'))"
            + "        OR (:channel <> 'MANUAL' AND EXISTS ("
            + "              SELECT 1 FROM sales sx WHERE sx.entry_no = s.entry_no"
            + "                AND sx.channel = :channel)))"
            + " GROUP BY okey"
            + " HAVING (CAST(:stateRank AS SIGNED) IS NULL"
            + "         OR (" + GROUP_STATE_RANK + ") = :stateRank)"
            + " ORDER BY MAX(s.trade_date) DESC, MIN(p.code), MIN(s.trade_seq), okey",
            countQuery = "SELECT COUNT(*) FROM (SELECT " + ORDER_KEY + " AS okey"
            + " FROM shipment s JOIN partners p ON p.id = s.partner_id"
            + " WHERE s.trade_date BETWEEN :from AND :to"
            + "   AND (CAST(:partnerId AS SIGNED) IS NULL OR p.id = :partnerId)"
            + "   AND (:partnerCode IS NULL OR p.code = :partnerCode)"
            + "   AND (:keyword IS NULL OR LOWER(p.name) LIKE :keyword"
            + "        OR LOWER(COALESCE(s.school_name,'')) LIKE :keyword"
            + "        OR LOWER(COALESCE(s.entry_no,'')) LIKE :keyword)"
            // ★접수경로(프론트 I-2). 경로는 **매출** 에 있고 이 쿼리는 발송 건을 센다 —
            //   등록번호로 매출을 되짚는다. 'MANUAL' 은 **값이 비어 있는 옛 주문까지** 포함한다
            //   (특약점 연동이 2026-11 에 열렸으므로 그 전 주문은 전부 수기다).
            + "   AND (:channel IS NULL"
            + "        OR (:channel = 'MANUAL' AND NOT EXISTS ("
            + "              SELECT 1 FROM sales sx WHERE sx.entry_no = s.entry_no"
            + "                AND sx.channel = 'ONLINE'))"
            + "        OR (:channel <> 'MANUAL' AND EXISTS ("
            + "              SELECT 1 FROM sales sx WHERE sx.entry_no = s.entry_no"
            + "                AND sx.channel = :channel)))"
            + " GROUP BY okey"
            + " HAVING (CAST(:stateRank AS SIGNED) IS NULL"
            + "         OR (" + GROUP_STATE_RANK + ") = :stateRank)) g",
            nativeQuery = true)
    org.springframework.data.domain.Page<String> findOrderKeyPage(
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("partnerId") Long partnerId,
            @Param("partnerCode") String partnerCode,
            @Param("keyword") String keyword,
            @Param("stateRank") Integer stateRank,
            @Param("channel") String channel,
            org.springframework.data.domain.Pageable pageable);

    /** 주문 키들에 묶인 발송 건 전부(삭제분 포함). {@link #findOrderKeyPage} 와 짝이다. */
    @Query(value = "SELECT s.* FROM shipment s WHERE " + ORDER_KEY + " IN (:keys)",
            nativeQuery = true)
    List<Shipment> findByOrderKeys(@Param("keys") Collection<String> keys);

    /**
     * CJ 송장 일괄 등록의 <b>매칭 쿼리</b>(F-30) — 수령인명 + 연락처로 발송 건을 찾는다.
     *
     * <p>‼️<b>CJ 파일에는 우리 작업번호가 없다.</b> 열이 11개
     * (No·상태·운송장번호·보내는분·내품수량·받는분·받는분전화번호·받는분주소·상품명·단품명·배송메시지)
     * 이고 그 안에 우리 식별자가 없어, 예전 양식의 '발송건ID' 기준으로는 매칭이 불가능하다.
     *
     * <p>★<b>연락처는 숫자만 비교한다.</b> 우리는 {@code 010-9963-7011} 로, CJ 파일은 표기가
     * 다를 수 있다. 하이픈·공백을 지우고 맞춘다.
     *
     * <p>‼️<b>후보가 둘 이상이면 호출부가 거부한다.</b> 같은 수령인·연락처로 여러 발송 건이
     * 있을 수 있고(다른 날짜·다른 거래처), 아무 쪽에 붙이면 <b>남의 송장이 붙는다</b>.
     *
     * <p>★삭제된 건과 <b>화물</b>은 제외한다 — 화물에는 송장을 넣을 수 없다(11/04 §3).
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT s.* FROM shipment s
             WHERE s.deleted_at IS NULL
               AND (s.delivery_type IS NULL OR s.delivery_type <> 'FREIGHT')
               AND s.trade_date BETWEEN :fromDate AND :toDate
               AND TRIM(COALESCE(s.receiver_name, '')) = :receiverName
               AND REPLACE(REPLACE(COALESCE(s.receiver_phone, ''), '-', ''), ' ', '') = :phoneDigits
            """, nativeQuery = true)
    List<Shipment> findForTrackingMatch(
            @org.springframework.data.repository.query.Param("receiverName") String receiverName,
            @org.springframework.data.repository.query.Param("phoneDigits") String phoneDigits,
            @org.springframework.data.repository.query.Param("fromDate") java.time.LocalDate fromDate,
            @org.springframework.data.repository.query.Param("toDate") java.time.LocalDate toDate);

    /**
     * <b>발송일이 빈 발송</b>을 연도별·진행상태별로 센다 — 이관 주문 일괄 발송완료 작업의
     * <b>대상 건수</b>다(발주처 확정 2026-11-24 §1: "돌리기 전에 연도별 대상 건수를 먼저").
     *
     * <p>★진행상태는 {@code Shipment#progressState()} 와 <b>같은 판정</b>을 SQL 로 쓴다 —
     * 삭제 → 취소 / 출력됨 → 발송준비중 / 접수단계 있으면 그 값 / 없으면 접수완료.
     * ({@code sentDate} 가 비어 있는 것만 세므로 발송완료 가지는 들어올 수 없다)
     * ‼️두 판정이 갈리면 「대상 건수」와 실제로 바뀌는 건수가 달라진다.
     *
     * <p>★<b>삭제분은 뺀다</b> — 지운 발송에 발송일을 채울 일은 없다.
     *
     * <p>반환 {@code Object[]}: [연도, 진행상태, 건수]. 연도는 거래일자 기준이다
     * (발송일을 그 날짜로 채우기로 했으므로 같은 축으로 세는 것이 맞다).
     */
    @Query(value = """
            SELECT YEAR(s.trade_date) AS yr,
                   CASE WHEN s.printed_at IS NOT NULL THEN 'READY_TO_SHIP'
                        WHEN s.intake_state IS NOT NULL THEN s.intake_state
                        ELSE 'RECEIVED' END AS state,
                   COUNT(*) AS cnt
              FROM shipment s
             WHERE s.deleted_at IS NULL
               AND s.sent_date IS NULL
             GROUP BY YEAR(s.trade_date),
                   CASE WHEN s.printed_at IS NOT NULL THEN 'READY_TO_SHIP'
                        WHEN s.intake_state IS NOT NULL THEN s.intake_state
                        ELSE 'RECEIVED' END
             ORDER BY yr, state
            """, nativeQuery = true)
    List<Object[]> missingSentDateByYear();

    /**
     * 위와 같은데 <b>이관분만</b> 세고, <b>주문 수</b>도 함께 낸다
     * (발주처 2026-11-26: "이관분만 연도별 주문 수·발송 수. 신규 등록 주문·[TEST]·ZZT1111 제외").
     *
     * <h3>★이관분을 어떻게 가리나 — <b>등록번호가 없다</b></h3>
     * 11/23 에 드린 641건 목록의 기준과 <b>같은 것</b>을 쓴다 — 그 641건은 전부
     * "접수경로 수기 · <b>등록번호 없음</b>" 이었다. 신규 등록은 매출등록번호({@code E-…})가 붙는다.
     *
     * <h3>★주문 수는 <b>발송 묶음 키</b>로 센다</h3>
     * {@link Shipment#entryNo} 가 비면 발송은 <b>(일자 + 거래처 + 학교 + 분류)</b> 로 묶인다
     * — 그 묶음 하나가 주문 하나다. 그래서 {@code COUNT(DISTINCT …)} 가 주문 수다.
     * ‼️묶음 키가 바뀌면 이 수도 바뀐다 — {@code Shipment} 의 그 주석과 <b>같이</b> 고칠 것.
     *
     * <p>★<b>검산</b> — <b>2026-01-02 ~ 10-31</b> 로 좁히면 주문 <b>641</b> · 발송 <b>1,217</b> 이어야 한다
     * (11/23 에 드린 목록이 그 기간이다). ‼️<b>연도 전체로 세면 다르다</b> — 2026 전체는
     * 11~12월이 더해져 654 주문 · 1,192 발송이다. 숫자를 비교할 때 <b>기간부터 맞출 것.</b>
     *
     * <p>★기간을 안 주면 전체다. 전체 발송 합계는 <b>18,257</b> 이고,
     * 이는 발주처가 말한 그 수와 같다(전체 18,260 중 신규 등록 3건을 뺀 값).
     *
     * <p>반환 {@code Object[]}: [연도, 진행상태, 주문 수, 발송 수].
     *
     * <p>‼️<b>{@code YEAR(...)} 를 {@code CAST(... AS UNSIGNED)} 로 감싼 이유</b> —
     * 안 감싸면 드라이버가 그 칸을 <b>날짜로</b> 돌려준다(실측: {@code Date=2069-01-01}).
     * 숫자로 읽다가 {@code ClassCastException} 으로 이 경로가 통째로 500 이었다.
     * ‼️그러면 {@code GROUP BY} 도 <b>똑같이 감싸야 한다</b> — 글자가 다르면
     * {@code only_full_group_by} 가 거부한다(이것도 500 으로 드러났다).
     */
    @Query(value = """
            SELECT CAST(YEAR(s.trade_date) AS UNSIGNED) AS yr,
                   CASE WHEN s.printed_at IS NOT NULL THEN 'READY_TO_SHIP'
                        WHEN s.intake_state IS NOT NULL THEN s.intake_state
                        ELSE 'RECEIVED' END AS state,
                   COUNT(DISTINCT CONCAT_WS('|', s.trade_date, s.partner_id,
                         COALESCE(s.school_code, ''), COALESCE(s.trade_class, ''))) AS orders,
                   COUNT(*) AS shipments
              FROM shipment s
              JOIN partners p ON p.id = s.partner_id
             WHERE s.deleted_at IS NULL
               AND s.sent_date IS NULL
               AND COALESCE(s.entry_no, '') = ''
               AND p.code NOT LIKE 'ZZT%'
               AND p.name NOT LIKE '[TEST]%'
               AND (:fromDate IS NULL OR s.trade_date >= :fromDate)
               AND (:toDate   IS NULL OR s.trade_date <= :toDate)
             GROUP BY CAST(YEAR(s.trade_date) AS UNSIGNED),
                   CASE WHEN s.printed_at IS NOT NULL THEN 'READY_TO_SHIP'
                        WHEN s.intake_state IS NOT NULL THEN s.intake_state
                        ELSE 'RECEIVED' END
             ORDER BY yr, state
            """, nativeQuery = true)
    List<Object[]> migratedMissingSentDateByYear(
            @org.springframework.data.repository.query.Param("fromDate") java.time.LocalDate fromDate,
            @org.springframework.data.repository.query.Param("toDate") java.time.LocalDate toDate);

    /**
     * 위 집계의 <b>행 목록</b> — 주문 하나가 한 줄이다(발주처 2026-11-26 "지우기 전에 대상 목록 먼저").
     *
     * <p>★집계({@link #migratedMissingSentDateByYear})와 <b>같은 조건·같은 묶음</b>을 쓴다 —
     * 갈리면 "목록 줄 수"와 "집계 건수"가 달라져 둘 다 못 믿는다.
     *
     * <p>★이 목록이 있어야 <b>11/23 에 드린 641행과 행 단위로 맞춰</b> 어느 줄이 더해지고
     * 빠졌는지 볼 수 있다. 집계만으로는 "주문 +13 · 발송 −25" 까지만 알고 정체를 못 짚는다.
     *
     * <p>반환 {@code Object[]}: [주문일, 거래처코드, 거래처명, 학교코드, 학교명, 분류, 진행상태, 발송건수].
     */
    @Query(value = """
            SELECT s.trade_date AS trade_date,
                   p.code AS partner_code,
                   p.name AS partner_name,
                   COALESCE(s.school_code, '') AS school_code,
                   COALESCE(MAX(s.school_name), '') AS school_name,
                   COALESCE(s.trade_class, '') AS trade_class,
                   CASE WHEN s.printed_at IS NOT NULL THEN 'READY_TO_SHIP'
                        WHEN s.intake_state IS NOT NULL THEN s.intake_state
                        ELSE 'RECEIVED' END AS state,
                   COUNT(*) AS shipments
              FROM shipment s
              JOIN partners p ON p.id = s.partner_id
             WHERE s.deleted_at IS NULL
               AND s.sent_date IS NULL
               AND COALESCE(s.entry_no, '') = ''
               AND p.code NOT LIKE 'ZZT%'
               AND p.name NOT LIKE '[TEST]%'
               AND (:fromDate IS NULL OR s.trade_date >= :fromDate)
               AND (:toDate   IS NULL OR s.trade_date <= :toDate)
             GROUP BY s.trade_date, p.code, p.name,
                   COALESCE(s.school_code, ''), COALESCE(s.trade_class, ''),
                   CASE WHEN s.printed_at IS NOT NULL THEN 'READY_TO_SHIP'
                        WHEN s.intake_state IS NOT NULL THEN s.intake_state
                        ELSE 'RECEIVED' END
             ORDER BY s.trade_date, p.code, school_code, trade_class
            """, nativeQuery = true)
    List<Object[]> migratedMissingSentDateRows(
            @org.springframework.data.repository.query.Param("fromDate") java.time.LocalDate fromDate,
            @org.springframework.data.repository.query.Param("toDate") java.time.LocalDate toDate);

    /**
     * 발송의 <b>등록번호를 비운다</b> — 이관분과 같은 모양을 만드는 <b>검증 전용</b>이다.
     *
     * <p>운영 발송 34,515건이 이 상태다(이관이 등록번호 없이 넣었다). 그 모양을 테스트에서
     * 재현해야 "이관분만 센다"를 못박을 수 있는데, 엔티티에 세터를 열면 <b>운영 코드가 쓸 수 있게</b> 된다.
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true)
    @Query("update Shipment s set s.entryNo = null where s.id = :id")
    void clearEntryNoForTest(@org.springframework.data.repository.query.Param("id") Long id);
}
