package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.*;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface EmailCredentialRepository extends JpaRepository<EmailCredential, String> {
    @Query("select new com.imhear.backend.domain.member.domain.PasswordCredential(m.id, c.passwordHash, m.status) "
            + "from EmailCredential c join c.member m where m.email = :email")
    Optional<PasswordCredential> findCredentialByEmail(@Param("email") String email);
}
