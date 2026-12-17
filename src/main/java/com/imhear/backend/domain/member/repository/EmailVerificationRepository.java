package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.EmailVerification;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, String> {
    @Query("select v.member.id from EmailVerification v where v.tokenHash = :hash")
    Optional<String> findMemberIdByTokenHash(@Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from EmailVerification v where v.tokenHash = :hash")
    Optional<EmailVerification> findLocked(@Param("hash") String hash);
}
