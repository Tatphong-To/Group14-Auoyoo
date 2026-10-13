package com.itproject.backend.service;

import com.itproject.backend.config.SiteSettings;
import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SeoServiceTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-14T10:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void sitemap_isCachedForTenMinutes_thenRebuiltFromDb() {
        CategoryService categories = mock(CategoryService.class);
        ProductRepository products = mock(ProductRepository.class);
        when(categories.getCategoryTree()).thenReturn(List.of());
        when(products.findSitemapEntries()).thenReturn(List.of());
        MutableClock clock = new MutableClock();
        SeoService seo = new SeoService(new SiteSettings("https://auoyoo.example.ac.th", "x@example.ac.th"), categories, products, clock);

        String first = seo.sitemapXml();
        clock.now = clock.now.plus(Duration.ofMinutes(9));
        assertThat(seo.sitemapXml()).isSameAs(first);
        verify(products, times(1)).findSitemapEntries();

        clock.now = clock.now.plus(Duration.ofMinutes(2));
        seo.sitemapXml();
        verify(products, times(2)).findSitemapEntries();
    }
}
