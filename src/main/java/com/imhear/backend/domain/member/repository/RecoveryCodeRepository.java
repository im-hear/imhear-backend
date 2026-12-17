package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.RecoveryCode;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RecoveryCodeRepository extends JpaRepository<RecoveryCode, String> {
    @Modifying
    @Query("delete from RecoveryCode c where c.memberId=:memberId")
    void deleteForMember(@Param("memberId") String memberId);
}
