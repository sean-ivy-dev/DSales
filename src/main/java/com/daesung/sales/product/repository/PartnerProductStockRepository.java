package com.daesung.sales.product.repository;

import com.daesung.sales.product.entity.PartnerProductStock;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 특약점 재고현황(10/31 회신 §3). */
public interface PartnerProductStockRepository extends JpaRepository<PartnerProductStock, Long> {

    Optional<PartnerProductStock> findByPartnerIdAndProductId(Long partnerId, Long productId);

    /** 그 거래처의 저장된 재고현황 전체(조회 화면이 노출 도서 목록과 합친다). */
    @Query("select s from PartnerProductStock s where s.partner.id = :partnerId")
    List<PartnerProductStock> findByPartnerId(@Param("partnerId") Long partnerId);

    /**
     * [관리자] <b>저장된 행 전체</b> — 거래처 · 도서까지 함께 읽는다.
     *
     * <p>‼️이 조회가 없어서 <b>시작값을 넣기 전·후를 숫자로 대조할 방법이 없었다</b>
     * (PM 지적 2026-12-01: 「전·후 대조용 관리자 조회를 넣어 주세요」).
     * 읽는 길이 <b>특약점 사이트 전용</b> 하나뿐이라, 거래처가 자기 것을 볼 수는 있어도
     * 관리자가 전체를 볼 수가 없었다.
     *
     * <p>★특약점이 11/12 부터 새 메뉴에서 직접 넣은 행이 섞여 있을 수 있다 —
     * 시작값으로 덮기 전에 <b>그 행이 무엇인지 사람이 보고 정해야 한다.</b>
     */
    @Query("""
            select s from PartnerProductStock s
              join fetch s.partner
              join fetch s.product
             order by s.partner.code, s.product.code
            """)
    List<PartnerProductStock> findAllForAdmin();
}