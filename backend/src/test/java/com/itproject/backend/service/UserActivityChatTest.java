package com.itproject.backend.service;

import com.itproject.backend.dto.HistoryDtos;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.AiChat;
import com.itproject.backend.entity.AiChatMessage;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.UserActivity;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.AiChatMessageRepository;
import com.itproject.backend.repository.AiChatRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserActivityRepository;
import com.itproject.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** บันทึก/อ่าน/ลบบทสนทนากับ AI ของหน้า /history (mock repository — ไม่ใช้ DB) */
class UserActivityChatTest {

    private static final String CHAT_KEY = "3f6c1a2e-8d4b-4c1f-9a7e-2b5d6c7e8f90";
    private static final Instant NOW = Instant.parse("2026-10-20T05:00:00Z");

    private final UserActivityRepository activities = mock(UserActivityRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AiChatRepository chats = mock(AiChatRepository.class);
    private final AiChatMessageRepository chatMessages = mock(AiChatMessageRepository.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private UserActivityService service;
    private User alice;

    @BeforeEach
    void setUp() {
        service = new UserActivityService(activities, users, mock(ProductRepository.class), mock(ProductService.class),
                mock(CategoryService.class), mock(RecommendationQueryParser.class), chats, chatMessages, objectMapper,
                Clock.fixed(NOW, ZoneOffset.UTC));
        alice = new User();
        alice.setId(7L);
        alice.setUsername("alice");
        when(users.findByUsername("alice")).thenReturn(Optional.of(alice));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("alice", null, List.of()));
        when(chats.save(any(AiChat.class))).thenAnswer(inv -> {
            AiChat c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(42L);
            }
            return c;
        });
        when(activities.findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(anyLong(), any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static ProductResponse product(int id, String name, String price) {
        BigDecimal p = new BigDecimal(price);
        return new ProductResponse(id, "Notebook", "ASUS", name, "16GB DDR5", p, p, "https://shop/" + id, "img" + id + ".jpg",
                "shop", LocalDate.of(2026, 10, 1));
    }

    private static RecommendationResponse answer(List<ProductResponse> products) {
        return new RecommendationResponse(true, null, "กรองตามสเปค: RAM มากกว่า 16 GB — พบ 2 รุ่นที่ตรง", "รุ่นแรกเหมาะกับงานหนัก",
                products, new RecommendationCriteria("Notebook", null, new BigDecimal("30000"), null, null, null));
    }

    // ===================== บันทึก =====================

    @Test
    void firstQuestion_createsChat_andStoresQuestionAnswerAndProductsAsTheyWere() {
        when(chats.findByUserIdAndClientKey(7L, CHAT_KEY)).thenReturn(Optional.empty());

        service.recordAiSearch("  โน้ตบุ๊ค  ram เกิน 16 ", answer(List.of(product(1, "Zenbook", "32900"))), CHAT_KEY);

        ArgumentCaptor<AiChat> chat = ArgumentCaptor.forClass(AiChat.class);
        verify(chats).save(chat.capture());
        assertThat(chat.getValue().getUserId()).isEqualTo(7L);
        assertThat(chat.getValue().getClientKey()).isEqualTo(CHAT_KEY);
        assertThat(chat.getValue().getCreatedAt()).isEqualTo(NOW);

        ArgumentCaptor<AiChatMessage> messages = ArgumentCaptor.forClass(AiChatMessage.class);
        verify(chatMessages, times(2)).save(messages.capture());
        AiChatMessage question = messages.getAllValues().get(0);
        AiChatMessage reply = messages.getAllValues().get(1);
        assertThat(question.getRole()).isEqualTo(AiChatMessage.Role.USER);
        assertThat(question.getText()).isEqualTo("โน้ตบุ๊ค ram เกิน 16");
        assertThat(question.getProducts()).isNull();
        assertThat(reply.getRole()).isEqualTo(AiChatMessage.Role.BOT);
        assertThat(reply.getText()).isEqualTo("กรองตามสเปค: RAM มากกว่า 16 GB — พบ 2 รุ่นที่ตรง\n\nรุ่นแรกเหมาะกับงานหนัก");
        assertThat(reply.getProducts()).contains("Zenbook").contains("32900");
        assertThat(reply.getChatId()).isEqualTo(42L);

        ArgumentCaptor<UserActivity> row = ArgumentCaptor.forClass(UserActivity.class);
        verify(activities).save(row.capture());
        assertThat(row.getValue().getChatId()).isEqualTo(42L);
        assertThat(row.getValue().getSource()).isEqualTo(UserActivity.Source.AI);
        assertThat(row.getValue().getBudgetMax()).isEqualByComparingTo("30000");
    }

    @Test
    void nextQuestion_sameChatKey_appendsToTheSameChat() {
        AiChat existing = new AiChat();
        existing.setId(9L);
        existing.setUserId(7L);
        existing.setClientKey(CHAT_KEY);
        existing.setCreatedAt(NOW.minusSeconds(300));
        when(chats.findByUserIdAndClientKey(7L, CHAT_KEY)).thenReturn(Optional.of(existing));

        service.recordAiSearch("ถูกกว่านี้", answer(List.of()), CHAT_KEY);

        assertThat(existing.getUpdatedAt()).isEqualTo(NOW);
        assertThat(existing.getCreatedAt()).isEqualTo(NOW.minusSeconds(300));
        ArgumentCaptor<AiChatMessage> messages = ArgumentCaptor.forClass(AiChatMessage.class);
        verify(chatMessages, times(2)).save(messages.capture());
        assertThat(messages.getAllValues()).allSatisfy(m -> assertThat(m.getChatId()).isEqualTo(9L));
        assertThat(messages.getAllValues().get(1).getProducts()).isNull();
    }

    @Test
    void sameQuestionWithinAMinute_inTheSameChat_isOneHistoryRow_butBothAnswersAreKept() {
        UserActivity last = new UserActivity();
        last.setQueryText("หูฟัง");
        last.setChatId(42L);
        last.setCreatedAt(NOW.minusSeconds(10));
        when(activities.findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(7L, UserActivity.Type.SEARCH)).thenReturn(Optional.of(last));
        when(chats.findByUserIdAndClientKey(7L, CHAT_KEY)).thenReturn(Optional.empty());

        service.recordAiSearch("หูฟัง", answer(List.of()), CHAT_KEY);

        verify(activities, never()).save(any());
        verify(chatMessages, times(2)).save(any());
    }

    @Test
    void sameQuestionInADifferentChat_isANewHistoryRow() {
        UserActivity last = new UserActivity();
        last.setQueryText("หูฟัง");
        last.setChatId(5L);
        last.setCreatedAt(NOW.minusSeconds(10));
        when(activities.findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(7L, UserActivity.Type.SEARCH)).thenReturn(Optional.of(last));
        when(chats.findByUserIdAndClientKey(7L, CHAT_KEY)).thenReturn(Optional.empty());

        service.recordAiSearch("หูฟัง", answer(List.of()), CHAT_KEY);

        verify(activities).save(any());
    }

    @Test
    void withoutChatKey_orMalformedKey_onlyTheSearchIsRecorded() {
        service.recordAiSearch("หูฟัง", answer(List.of()));
        service.recordAiSearch("เมาส์", answer(List.of()), "x");
        service.recordAiSearch("คีย์บอร์ด", answer(List.of()), "'; DROP TABLE ai_chat; --");

        verifyNoInteractions(chats, chatMessages);
        verify(activities, times(3)).save(argThat(a -> a.getChatId() == null));
    }

    @Test
    void guest_isNeverRecorded() {
        SecurityContextHolder.clearContext();
        service.recordAiSearch("หูฟัง", answer(List.of()), CHAT_KEY);
        verifyNoInteractions(chats, chatMessages);
        verify(activities, never()).save(any());
    }

    @Test
    void autoRecommend_isRecordedOnlyWithAChat() {
        service.recordAutoRecommend(answer(List.of()), null);
        verifyNoInteractions(chats, chatMessages, activities);

        when(chats.findByUserIdAndClientKey(7L, CHAT_KEY)).thenReturn(Optional.empty());
        service.recordAutoRecommend(answer(List.of()), CHAT_KEY);
        ArgumentCaptor<AiChatMessage> messages = ArgumentCaptor.forClass(AiChatMessage.class);
        verify(chatMessages, times(2)).save(messages.capture());
        assertThat(messages.getAllValues().get(0).getText()).isEqualTo("แนะนำอัตโนมัติ");
    }

    @Test
    void botText_matchesWhatTheChatPageShows() {
        assertThat(UserActivityService.botText(new RecommendationResponse(false, null, null, null, List.of())))
                .isEqualTo("ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า");
        assertThat(UserActivityService.botText(new RecommendationResponse(false, null, "ขอทราบงบประมาณ", "x", List.of())))
                .isEqualTo("ขอทราบงบประมาณ");
        assertThat(UserActivityService.botText(new RecommendationResponse(true, null, null, "คำอธิบาย", List.of())))
                .isEqualTo("คำอธิบาย");
        assertThat(UserActivityService.botText(new RecommendationResponse(true, null, "", null, List.of()))).isNull();
    }

    // ===================== อ่าน =====================

    private static UserActivity row(long id, String query, Long chatId, int minute) {
        UserActivity a = new UserActivity();
        a.setId(id);
        a.setType(UserActivity.Type.SEARCH);
        a.setSource(UserActivity.Source.AI);
        a.setQueryText(query);
        a.setChatId(chatId);
        a.setCreatedAt(NOW.plusSeconds(minute * 60L));
        return a;
    }

    @Test
    void questionsOfOneChat_areOneHistoryItem_titledByTheFirstQuestion() {
        List<HistoryDtos.Item> items = UserActivityService.collapseChats(List.of(
                row(1, "โน้ตบุ๊ค ram เกิน 16", 42L, 0),
                row(2, "หูฟัง", null, 1),
                row(3, "ถูกกว่านี้", 42L, 2),
                row(4, "ขอ asus", 42L, 3)));

        assertThat(items).extracting(HistoryDtos.Item::id).containsExactly(1L, 2L);
        assertThat(items.get(0).title()).isEqualTo("โน้ตบุ๊ค ram เกิน 16");
        assertThat(items.get(0).chatId()).isEqualTo(42L);
        assertThat(items.get(0).questionCount()).isEqualTo(3);
        assertThat(items.get(1).chatId()).isNull();
        assertThat(items.get(1).questionCount()).isNull();
    }

    @Test
    void chat_isReadBackWithProductsAsTheyWere() {
        AiChat chat = new AiChat();
        chat.setId(42L);
        chat.setUserId(7L);
        chat.setCreatedAt(NOW);
        chat.setUpdatedAt(NOW.plusSeconds(60));
        when(chats.findByIdAndUserId(42L, 7L)).thenReturn(Optional.of(chat));
        AiChatMessage q = new AiChatMessage();
        q.setId(1L);
        q.setRole(AiChatMessage.Role.USER);
        q.setText("โน้ตบุ๊ค");
        q.setCreatedAt(NOW);
        AiChatMessage a = new AiChatMessage();
        a.setId(2L);
        a.setRole(AiChatMessage.Role.BOT);
        a.setText("แนะนำรุ่นนี้");
        a.setProducts(objectMapper.writeValueAsString(List.of(product(1, "Zenbook", "32900"))));
        a.setCreatedAt(NOW);
        when(chatMessages.findByChatIdOrderByIdAsc(42L)).thenReturn(List.of(q, a));

        HistoryDtos.Chat read = service.chat(42L);

        assertThat(read.messages()).extracting(HistoryDtos.ChatMessage::role).containsExactly("user", "bot");
        assertThat(read.messages().get(0).products()).isEmpty();
        ProductResponse p = read.messages().get(1).products().get(0);
        assertThat(p.getProductName()).isEqualTo("Zenbook");
        assertThat(p.getPriceMin()).isEqualByComparingTo("32900");
        assertThat(p.getPriceAsOf()).isEqualTo(LocalDate.of(2026, 10, 1));
    }

    @Test
    void someoneElsesChat_isNotFound() {
        when(chats.findByIdAndUserId(42L, 7L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.chat(42L))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
    }

    @Test
    void brokenProductsJson_showsTheTextWithoutProducts() {
        AiChat chat = new AiChat();
        chat.setId(42L);
        when(chats.findByIdAndUserId(42L, 7L)).thenReturn(Optional.of(chat));
        AiChatMessage a = new AiChatMessage();
        a.setId(2L);
        a.setRole(AiChatMessage.Role.BOT);
        a.setText("แนะนำรุ่นนี้");
        a.setProducts("{not json");
        when(chatMessages.findByChatIdOrderByIdAsc(42L)).thenReturn(List.of(a));

        assertThat(service.chat(42L).messages().get(0).products()).isEmpty();
    }

    // ===================== ลบ =====================

    @Test
    void deletingAChatItem_deletesTheWholeChat() {
        when(activities.findByIdAndUserId(1L, 7L)).thenReturn(Optional.of(row(1, "โน้ตบุ๊ค", 42L, 0)));
        when(chats.deleteOwned(42L, 7L)).thenReturn(1);

        service.delete(1L);

        verify(chats).deleteOwned(42L, 7L);
        verify(activities, never()).deleteOwned(anyLong(), anyLong());
    }

    @Test
    void deletingAnOrdinaryItem_deletesOnlyThatRow() {
        when(activities.findByIdAndUserId(2L, 7L)).thenReturn(Optional.of(row(2, "หูฟัง", null, 0)));
        when(activities.deleteOwned(2L, 7L)).thenReturn(1);

        service.delete(2L);

        verify(activities).deleteOwned(2L, 7L);
        verify(chats, never()).deleteOwned(anyLong(), anyLong());
    }

    @Test
    void deletingSomeoneElsesItem_isNotFound() {
        when(activities.findByIdAndUserId(3L, 7L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.delete(3L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
    }

    @Test
    void deleteAll_removesChatsToo() {
        service.deleteAll();
        verify(chats).deleteAllOwned(7L);
        verify(activities).deleteAllOwned(7L);
    }
}
