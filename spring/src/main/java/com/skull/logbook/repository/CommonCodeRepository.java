package com.skull.logbook.repository;

import com.skull.logbook.entity.CommonCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CommonCodeRepository extends JpaRepository<CommonCode, String> {

    /** 그룹 안에서 명칭으로 공통 코드 단건 조회 */
    Optional<CommonCode> findFirstByCodeGroup_GroupCodeAndCodeNameOrderByCodeValue(String groupCode, String codeName);

    /** 위와 같지만, 트랜잭션 시작 뒤에 다른 요청이 저장한 코드까지 읽음 (채번 직전 재확인용) */
    @Query(value = "SELECT * FROM commonCode c WHERE c.groupCode = :groupCode AND c.codeName = :codeName " +
            "ORDER BY c.codeValue LIMIT 1 FOR UPDATE",
            nativeQuery = true)
    Optional<CommonCode> findCommittedByCodeName(@Param("groupCode") String groupCode, @Param("codeName") String codeName);

    /** 채번을 위한 최댓값 조회 (T + 숫자 형태) */
    @Query(value = "SELECT MAX(CAST(SUBSTRING(c.codeValue, 2) AS UNSIGNED)) " +
            "FROM commonCode c WHERE c.groupCode = :groupCode FOR UPDATE",
            nativeQuery = true)
    Integer findMaxNumericValueByGroupCode(@Param("groupCode") String groupCode);

    @Query("SELECT c.codeName FROM CommonCode c WHERE c.codeGroup.groupCode = :groupCode AND c.useYn = 'Y'")
    List<String> findCodeNamesByGroupCode(@Param("groupCode") String groupCode);

    /** 관리자용: 삭제되지 않은 전체 공통코드 (그룹 정보 포함, 그룹코드·정렬순) */
    @Query("SELECT c FROM CommonCode c JOIN FETCH c.codeGroup g WHERE c.deletedAt IS NULL AND g.deletedAt IS NULL ORDER BY g.groupCode, c.sortOrder")
    List<CommonCode> findAllWithGroupOrderByGroupCodeAndSortOrder();

    /** 그룹코드로 공통코드 조회 (역할 등) */
    @Query("SELECT c FROM CommonCode c JOIN FETCH c.codeGroup g WHERE g.groupCode = :groupCode AND c.deletedAt IS NULL AND g.deletedAt IS NULL ORDER BY c.sortOrder")
    List<CommonCode> findByGroupCodeOrderBySortOrder(@Param("groupCode") String groupCode);
}
