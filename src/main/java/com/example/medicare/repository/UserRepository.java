package com.example.medicare.repository;

import com.example.medicare.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);
    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
            "SELECT u FROM User u WHERE u.email = :email"
    )
    Optional<User> findByEmailForUpdate(
            @org.springframework.data.repository.query.Param("email")
            String email
    );
    Optional<User> findByGoogleSub(String googleSub);

    boolean existsByEmail(String email);
}