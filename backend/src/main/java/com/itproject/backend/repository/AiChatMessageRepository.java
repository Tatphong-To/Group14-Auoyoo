package com.itproject.backend.repository;

import com.itproject.backend.entity.AiChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** อ่านผ่าน chatId ที่ตรวจเจ้าของแล้ว (AiChatRepository.findByIdAndUserId) เท่านั้น */
public interface AiChatMessageRepository extends JpaRepository<AiChatMessage, Long> {

    List<AiChatMessage> findByChatIdOrderByIdAsc(Long chatId);
}
