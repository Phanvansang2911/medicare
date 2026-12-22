package com.example.medicare.repository;
import com.example.medicare.entity.PasswordResetOtp;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
public interface PasswordResetOtpRepository
        extends JpaRepository<PasswordResetOtp, Long> {
    Optional<PasswordResetOtp> findByUserId(Long userId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p
            FROM PasswordResetOtp p
            WHERE p.user.id = :userId
            """)
    Optional<PasswordResetOtp> findByUserIdForUpdate(
            @Param("userId") Long userId
    );
}
