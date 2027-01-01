package com.skull.logbook.repository;

import com.skull.logbook.entity.CommonCodeGroup;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CommonCodeGroupRepository extends JpaRepository<CommonCodeGroup, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM CommonCodeGroup g WHERE g.groupCode = :groupCode")
    Optional<CommonCodeGroup> findForUpdate(@Param("groupCode") String groupCode);
}
