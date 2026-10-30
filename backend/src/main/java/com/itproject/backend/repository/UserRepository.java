package com.itproject.backend.repository;

import com.itproject.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    Optional<User> findByEmail(String email);
    Optional<User> findByGoogleSub(String googleSub);
    /** List: อีเมลเดียวกันที่ต่างแค่ตัวพิมพ์อาจมีมากกว่า 1 บัญชี (สมัครก่อนมีการเช็ก) — ผูก Google เฉพาะตอนเจอบัญชีเดียว */
    List<User> findByEmailIgnoreCase(String email);
    long countByRole(String role);

    /**
     * ลบบัญชีด้วย SQL ตรง: flush งานค้างก่อน (เช่น รหัสยืนยันที่เพิ่งใช้) แล้วให้ DB ลบแถวที่ผูกกันด้วย ON DELETE CASCADE
     * (ไม่ผ่าน persistence context — entity ลูกที่โหลดค้างอยู่จะไม่ทำให้ Hibernate ฟ้องว่าอ้างถึง User ที่ถูกลบ)
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM User u WHERE u.id = :id")
    int deleteAccountById(@Param("id") Long id);
    boolean existsByUsername(String username);
    boolean existsByEmail(String email);
}
