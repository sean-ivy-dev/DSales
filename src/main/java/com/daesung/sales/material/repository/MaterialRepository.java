package com.daesung.sales.material.repository;

import com.daesung.sales.material.entity.Material;
import com.daesung.sales.product.entity.MaterialType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MaterialRepository extends JpaRepository<Material, Long> {

    Optional<Material> findByCode(String code);

    boolean existsByCode(String code);

    /**
     * 목록. 자재구분·사용여부·검색어(코드/자재명)·<b>분류(다중선택)</b>로 좁힌다.
     *
     * <p>‼️{@code anyCat=true} 면 분류를 안 거른다 — 빈 목록을 넘겨 "아무것도 안 나옴"이
     * 되는 것을 막는다(다른 다중선택 조회와 같은 규칙).
     * <p>‼️{@code catCodes} 에 {@code "__NONE__"} 을 섞으면 <b>분류가 빈 자재</b>도 함께 낸다 —
     * 기존 54종을 화면에서 찾아 분류를 채워 넣는 작업이 이 조회로 이뤄진다.
     */
    @Query("""
            select m from Material m
             where (:type is null or m.materialType = :type)
               and (:useYn is null or m.useYn = :useYn)
               and (:keyword is null or m.code like %:keyword% or m.name like %:keyword%)
               and (:anyCat = true
                    or m.catCode in :catCodes
                    or (:withNoCat = true and m.catCode is null))
             order by m.materialType, m.code
            """)
    List<Material> search(@Param("type") MaterialType type,
                          @Param("useYn") Boolean useYn,
                          @Param("keyword") String keyword,
                          @Param("anyCat") boolean anyCat,
                          @Param("catCodes") List<String> catCodes,
                          @Param("withNoCat") boolean withNoCat);
}
