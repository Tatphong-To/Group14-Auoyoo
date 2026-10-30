package com.itproject.backend.repository;

import com.itproject.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    Optional<User> findByEmail(String email);
    Optional<User> findByGoogleSub(String googleSub);
    /** List: อีเมลเดียวกันที่ต่างแค่ตัวพิมพ์อาจมีมากกว่า 1 บัญชี (สมัครก่อนมีการเช็ก) — ผูก Google เฉพาะตอนเจอบัญชีเดียว */
    List<User> findByEmailIgnoreCase(String email);
    boolean existsByUsername(String username);
    boolean existsByEmail(String email);
}
