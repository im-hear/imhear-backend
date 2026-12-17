package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.PasskeyCredential;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PasskeyCredentialRepository extends JpaRepository<PasskeyCredential, String> {
    boolean existsByMemberId(String memberId);

    java.util.List<PasskeyCredential> findByMemberId(String memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PasskeyCredential c where c.id=:id")
    Optional<PasskeyCredential> findLocked(@Param("id") String id);

    @Modifying
    @Query("delete from PasskeyCredential c where c.memberId=:memberId")
    void deleteForMember(@Param("memberId") String memberId);
}
