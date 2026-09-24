package com.itproject.backend.service;

import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.Favorite;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.llm.LlmNarrationService;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test ของโหมด auto() — แยกเคส guest (สินค้าใหม่ล่าสุด) กับ user ที่ login และมี favorite (ตามหมวดที่ถูกใจ)
 * mock LLM ทั้งหมด ไม่ต้องมี Ollama
 */
@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    @Mock private ProductService productService;
    @Mock private ProductRepository productRepository;
    @Mock private FavoriteRepository favoriteRepository;
    @Mock private UserRepository userRepository;
    @Mock private RecommendationQueryParser queryParser;
    @Mock private LlmNarrationService narrationService;

    private RecommendationService service;

    @BeforeEach
    void setUp() {
        service = new RecommendationService(productService, productRepository, favoriteRepository,
                userRepository, queryParser, narrationService);
        lenient().when(narrationService.explainRecommendation(any())).thenReturn("คำอธิบาย");
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void auto_guest_returnsNewestProducts() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        when(userRepository.findByUsername("anonymousUser")).thenReturn(Optional.empty());
        when(productRepository.findAllByOrderByCreatedAtDesc(any(Pageable.class)))
                .thenReturn(List.of(product(1, "Notebook")));

        RecommendationResponse res = service.auto();

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getReason()).isEqualTo("สินค้าใหม่ล่าสุด");
        assertThat(res.getProducts()).extracting("id").containsExactly(1);
        verify(productRepository, never()).findByCategoryInAndIdNotIn(anyList(), anyList(), any());
    }

    @Test
    void auto_loggedInWithFavorites_usesFavoritedCategoriesAndExcludesFavorites() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "alice", null, AuthorityUtils.NO_AUTHORITIES));
        User alice = new User();
        alice.setId(7L);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(favoriteRepository.findFavoritedCategories(7L)).thenReturn(List.of("Mouse"));
        when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(new Favorite(7L, 10)));
        when(productRepository.findByCategoryInAndIdNotIn(eq(List.of("Mouse")), eq(List.of(10)), any(Pageable.class)))
                .thenReturn(List.of(product(11, "Mouse")));

        RecommendationResponse res = service.auto();

        assertThat(res.getReason()).isEqualTo("จากหมวดที่คุณถูกใจ");
        assertThat(res.getProducts()).extracting("id").containsExactly(11);
        verify(productRepository, never()).findAllByOrderByCreatedAtDesc(any());
    }

    @Test
    void query_unsupportedProductType_answersPolitelyWithoutCallingLlm() {
        when(queryParser.parse("แผ่นรองเมาส์ งบ 300")).thenReturn(
                new RecommendationQueryParser.ParsedQuery(null, null, new java.math.BigDecimal("300"), null, true));

        RecommendationResponse res = service.query("แผ่นรองเมาส์ งบ 300");

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo("ขออภัย ตอนนี้ยังไม่มีสินค้าประเภทนี้ในระบบ");
        assertThat(res.getProducts()).isEmpty();
        verifyNoInteractions(narrationService, productService);
    }

    private static Product product(int id, String category) {
        Product p = new Product();
        p.setId(id);
        p.setCategory(category);
        p.setBrand("HP");
        p.setProductName("P" + id);
        return p;
    }
}
